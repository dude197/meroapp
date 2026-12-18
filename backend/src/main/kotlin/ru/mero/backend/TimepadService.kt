package ru.mero.backend

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.security.MessageDigest
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import org.slf4j.LoggerFactory

// The feed is shared across users. Only the single loader consumes a refresh quota.
internal class TimepadFeedCache(private val now: () -> Instant = Instant::now) {
    private val mutex = Mutex()
    private var events: List<EventDto>? = null
    private var expiresAt = Instant.MIN

    suspend fun get(load: suspend () -> List<EventDto>): List<EventDto> = mutex.withLock {
        events?.let { if (now().isBefore(expiresAt)) return@withLock it }
        load().also {
            events = it
            expiresAt = now().plusSeconds(30 * 60)
        }
    }
}

class TimepadService(
    private val config: AppConfig,
    private val rateLimitService: RateLimitService,
) {
    private val log = LoggerFactory.getLogger(TimepadService::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val feed = TimepadFeedCache()
    private val nominatimMutex = Mutex()
    private val geocodingCache = ConcurrentHashMap<String, Pair<Double, Double>>()

    suspend fun fetchEvents(userId: String): List<EventDto> = feed.get {
        val token = config.timepadToken?.takeIf { it.isNotBlank() }
            ?: throw ApiException(HttpStatusCode.ServiceUnavailable, "Timepad не настроен на сервере")
        rateLimitService.check("timepad:refresh:$userId", 5, Duration.ofHours(1))
        loadAndMap(token, Instant.now())
    }

    private suspend fun loadAndMap(token: String, now: Instant): List<EventDto> {
        val zone = ZoneId.of("Europe/Moscow")
        val moscowNow = now.atZone(zone)
        val from = moscowNow.toLocalDate().atStartOfDay(zone).toOffsetDateTime()
        val to = moscowNow.plusDays(7).toOffsetDateTime()
        val values = linkedMapOf<Long, TimepadRawEvent>()
        for (city in listOf("Москва", "Московская область")) {
            val cityEvents = fetchCity(city, from, to, token)
            log.info("Timepad {}: получено {} записей", city, cityEvents.size)
            cityEvents.forEach { values.putIfAbsent(it.id, it) }
        }
        val parsed = values.values.mapNotNull { it.toRawEvent() }
        log.info("Timepad: уникальных={}, после разбора={}", values.size, parsed.size)
        val needsGeocoding = parsed.filter { it.lat == null && it.address != null }
        val uniqueAddresses = needsGeocoding.distinctBy { cacheKey(it.address!!, it.city) }
        val resolved = mutableMapOf<String, Pair<Double, Double>>()
        val batches = uniqueAddresses.chunked(8)
        val geocodingDeadline = Instant.now().plusSeconds(45)
        for ((batchIndex, batch) in batches.withIndex()) {
            if (Instant.now().isAfter(geocodingDeadline)) break
            val results = coroutineScope {
                batch.map { event -> async { geocode(event.address!!, event.city) } }.awaitAll()
            }
            batch.zip(results).forEach { (event, coordinates) ->
                if (coordinates != null) resolved[cacheKey(event.address!!, event.city)] = coordinates
            }
            if (batchIndex + 1 < batches.size) delay(300)
        }
        needsGeocoding.forEach { event ->
            resolved[cacheKey(event.address!!, event.city)]?.let { (lat, lng) ->
                event.lat = lat
                event.lng = lng
            }
        }
        val events = parsed.filter { it.lat != null && it.lng != null }.map { it.toEventDto(now) }
        log.info("Timepad: адресов={}, уникальных адресов={}, с координатами={}", needsGeocoding.size, uniqueAddresses.size, events.size)
        return events
    }

    private suspend fun fetchCity(
        city: String,
        startMin: OffsetDateTime,
        startMax: OffsetDateTime,
        token: String,
    ): List<TimepadRawEvent> {
        val result = mutableListOf<TimepadRawEvent>()
        var skip = 0
        while (result.size < 1000) {
            val query = linkedMapOf(
                "limit" to "100",
                "skip" to skip.toString(),
                "sort" to "+starts_at",
                "cities" to city,
                "starts_at_min" to DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(startMin),
                "starts_at_max" to DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(startMax),
                "fields" to "id,url,name,description_short,starts_at,ends_at,location,categories,min_price,is_free,poster_image",
            ).toQueryString()
            val request = HttpRequest.newBuilder(URI.create("https://api.timepad.ru/v1/events?$query"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $token")
                .GET()
                .build()
            val response = send(request)
            if (response.statusCode() != 200) {
                throw ApiException(HttpStatusCode.BadGateway, "Timepad вернул ошибку ${response.statusCode()}")
            }
            val page = try {
                json.decodeFromString<TimepadResponse>(response.body())
            } catch (_: RuntimeException) {
                throw ApiException(HttpStatusCode.BadGateway, "Timepad вернул некорректный JSON")
            }
            result.addAll(page.values)
            if (page.values.size < 100 || result.size >= page.total) break
            skip += 100
        }
        return result
    }

    private suspend fun geocode(address: String, city: String): Pair<Double, Double>? {
        val key = cacheKey(address, city)
        geocodingCache[key]?.let { return it }
        val cached = dbQuery {
            GeocodingCache.selectAll().where { GeocodingCache.key eq key }.singleOrNull()
        }
        if (cached != null) {
            val lat = cached[GeocodingCache.lat]
            val lng = cached[GeocodingCache.lng]
            if (lat != null && lng != null) {
                return (lat to lng).also { geocodingCache[key] = it }
            }
            val age = Duration.between(cached[GeocodingCache.updatedAt], Instant.now())
            if (age < Duration.ofHours(24)) return null
        }

        val locality = city.trim().ifBlank { "Москва" }
        val variants = addressVariants(address)
        var result: Pair<Double, Double>? = null
        for (variant in variants) {
            val query = if (variant.contains(locality, ignoreCase = true)) variant else "$variant, $locality"
            result = requestCoordinates(
                linkedMapOf(
                    "q" to query,
                    "format" to "json",
                    "limit" to "5",
                    "countrycodes" to "ru",
                    "viewbox" to "35.0,57.0,40.5,54.25",
                    "bounded" to "1",
                    "accept-language" to "ru",
                ),
            )
            if (result != null) break
            result = requestCoordinates(
                linkedMapOf(
                    "street" to variant,
                    "city" to locality,
                    "format" to "json",
                    "limit" to "5",
                    "countrycodes" to "ru",
                    "viewbox" to "35.0,57.0,40.5,54.25",
                    "bounded" to "1",
                    "accept-language" to "ru",
                ),
            )
            if (result != null) break
        }
        saveGeocodingResult(key, address, city, result)
        if (result != null) geocodingCache[key] = result
        return result
    }

    private fun addressVariants(address: String): List<String> {
        val cleaned = address
            .lineSequence().firstOrNull().orEmpty()
            .replace(Regex("\\bд\\.\\s*"), "")
            .replace(Regex(",?\\s*стр\\.\\s*\\d+\\w*", RegexOption.IGNORE_CASE), "")
            .replace(Regex(",?\\s*корп\\.\\s*\\d+\\w*", RegexOption.IGNORE_CASE), "")
            .replace(Regex(",?\\s*вл\\.\\s*\\d+\\w*", RegexOption.IGNORE_CASE), "")
            .replace(Regex(",\\s*,"), ",")
            .replace(Regex("\\s+"), " ")
            .trim()
        val withoutDetails = cleaned
            .replace(Regex("\\([^)]*\\)"), "")
            .replace(Regex(",?\\s*(этаж|офис|помещение|зал|вход)\\s*[-№A-Za-zА-Яа-я0-9 ]*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim(' ', ',', ';')
        return linkedSetOf(cleaned, withoutDetails).filter { it.isNotBlank() }
    }

    private suspend fun requestCoordinates(parameters: Map<String, String>): Pair<Double, Double>? {
        val request = HttpRequest.newBuilder(
            URI.create("https://nominatim.openstreetmap.org/search?${parameters.toQueryString()}"),
        )
            .timeout(Duration.ofSeconds(6))
            .header("Accept", "application/json")
            .header("User-Agent", "MeroBackend/1.0 (contact@mero.app)")
            .GET()
            .build()
        val response = try {
            nominatimMutex.withLock {
                rateLimitService.await("nominatim:global", Duration.ofSeconds(1))
                send(request)
            }
        } catch (_: ApiException) {
            return null
        }
        if (response.statusCode() != 200) return null
        val results = try {
            Json.parseToJsonElement(response.body()).jsonArray
        } catch (_: RuntimeException) {
            return null
        }
        for (item in results) {
            val obj = item.jsonObject
            val lat = obj["lat"]?.asString()?.toDoubleOrNull()
            val lng = obj["lon"]?.asString()?.toDoubleOrNull()
            if (lat != null && lng != null && inMoscow(lat, lng)) return lat to lng
        }
        return null
    }

    private suspend fun saveGeocodingResult(
        key: String,
        address: String,
        city: String,
        coordinates: Pair<Double, Double>?,
    ) = dbQuery {
        val now = Instant.now()
        val inserted = GeocodingCache.insertIgnore {
            it[GeocodingCache.key] = key
            it[GeocodingCache.address] = address
            it[GeocodingCache.city] = city
            it[lat] = coordinates?.first
            it[lng] = coordinates?.second
            it[updatedAt] = now
        }
        if (inserted.insertedCount == 0) {
            GeocodingCache.update({ GeocodingCache.key eq key }) {
                it[GeocodingCache.address] = address
                it[GeocodingCache.city] = city
                it[lat] = coordinates?.first
                it[lng] = coordinates?.second
                it[updatedAt] = now
            }
        }
    }

    private fun cacheKey(address: String, city: String): String {
        val normalized = "${city.trim().lowercase()}|${address.trim().lowercase().replace(Regex("\\s+"), " ")}"
        return MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private suspend fun send(request: HttpRequest): HttpResponse<String> = try {
        withContext(Dispatchers.IO) {
            client.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        }
    } catch (_: IOException) {
        throw ApiException(HttpStatusCode.BadGateway, "Внешний сервис временно недоступен")
    }

    private fun TimepadRawEvent.toRawEvent(): RawEvent? {
        val startAt = parseMoscowTime(starts_at) ?: return null
        val location = location
        var coordinates: Pair<Double, Double>? = null
        if (location != null) {
            val list = location.coordinates
            if (list != null && list.size >= 2) {
                coordinates = resolveCoordinates(list[0].asString()?.toDoubleOrNull(), list[1].asString()?.toDoubleOrNull())
            }
            if (coordinates == null) {
                coordinates = resolveCoordinates(
                    location.latitude.asString()?.toDoubleOrNull(),
                    location.longitude.asString()?.toDoubleOrNull(),
                )
            }
        }
        val category = categories.firstNotNullOfOrNull { raw ->
            categoryTags[raw.name]?.let { tag -> tag to (categoryIcons[raw.name] ?: "event") }
        } ?: ("Событие" to "event")
        return RawEvent(
            id = id,
            url = url,
            title = cleanText(name).ifBlank { "Событие" },
            description = description_short?.let { cleanText(it) }?.takeIf { it.isNotBlank() }?.take(300),
            emoji = category.second,
            tag = category.first,
            address = location?.address?.lineSequence()?.firstOrNull()?.trim().nullIfBlank(),
            city = location?.city.nullIfBlank() ?: "Москва",
            startAt = startAt,
            endAt = ends_at?.let { parseMoscowTime(it) },
            is_free = is_free ?: false,
            price = if (is_free == true) null else min_price,
            photoUrl = poster_image?.uploadcare_url ?: poster_image?.default_url,
            lat = coordinates?.first,
            lng = coordinates?.second,
        )
    }

    private fun RawEvent.toEventDto(now: Instant): EventDto {
        val minutesUntilStart = Duration.between(now, startAt).toMinutes()
        return EventDto(
            id = "tp_$id",
            externalUrl = url,
            title = title,
            description = description,
            emoji = emoji,
            tag = tag,
            lat = lat!!,
            lng = lng!!,
            address = address,
            city = city,
            startAt = startAt.toString(),
            endAt = endAt?.toString(),
            isFree = is_free,
            price = price,
            photoUrl = photoUrl,
            status = EventStatus.active,
            isHot = minutesUntilStart <= 180 && minutesUntilStart >= -60,
            priority = 0,
            maxParticipants = 0,
            currentParticipants = 0,
            ageMin = 0,
            createdByAdminId = "timepad",
            createdAt = now.toString(),
        )
    }

    private fun parseMoscowTime(value: String): Instant? = try {
        val normalized = value.replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2")
        OffsetDateTime.parse(normalized).toInstant()
    } catch (_: RuntimeException) {
        try {
            LocalDateTime.parse(value).atZone(ZoneId.of("Europe/Moscow")).toInstant()
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun resolveCoordinates(first: Double?, second: Double?): Pair<Double, Double>? {
        if (first == null || second == null || (first == 0.0 && second == 0.0)) return null
        if (inMoscow(first, second)) return first to second
        if (inMoscow(second, first)) return second to first
        return null
    }

    private fun inMoscow(lat: Double, lng: Double): Boolean =
        lat in 54.25..57.0 && lng in 35.0..40.5

    private fun cleanText(value: String): String = value
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.content

    private fun Map<String, String>.toQueryString(): String = entries.joinToString("&") { (key, value) ->
        "${URLEncoder.encode(key, Charsets.UTF_8)}=${URLEncoder.encode(value, Charsets.UTF_8)}"
    }

    private data class RawEvent(
        val id: Long,
        val url: String?,
        val title: String,
        val description: String?,
        val emoji: String,
        val tag: String,
        val address: String?,
        val city: String,
        val startAt: Instant,
        val endAt: Instant?,
        val is_free: Boolean,
        val price: Double?,
        val photoUrl: String?,
        var lat: Double?,
        var lng: Double?,
    )

    private companion object {
        val categoryTags = mapOf(
            "Музыка" to "Концерт",
            "Театры" to "Концерт",
            "Кино" to "Кино",
            "Спорт" to "Спорт",
            "Еда" to "Еда",
            "Искусство и культура" to "Выставка",
            "IT и технологии" to "Лекция",
            "Наука" to "Лекция",
            "Бизнес" to "Нетворкинг",
            "Развлечения" to "Вечеринка",
            "Красота и здоровье" to "Спорт",
            "Образование" to "Учёба",
        )
        val categoryIcons = mapOf(
            "Музыка" to "music",
            "Театры" to "theater",
            "Кино" to "cinema",
            "Спорт" to "sport",
            "Еда" to "food",
            "Искусство и культура" to "art",
            "IT и технологии" to "education",
            "Наука" to "education",
            "Бизнес" to "network",
            "Развлечения" to "party",
            "Красота и здоровье" to "fitness",
            "Образование" to "education",
        )
    }
}

@Serializable
private data class TimepadResponse(val total: Int = 0, val values: List<TimepadRawEvent> = emptyList())

@Serializable
private data class TimepadRawEvent(
    val id: Long,
    val url: String? = null,
    val name: String = "Событие",
    val description_short: String? = null,
    val starts_at: String,
    val ends_at: String? = null,
    val location: TimepadLocation? = null,
    val categories: List<TimepadCategory> = emptyList(),
    val min_price: Double? = null,
    val is_free: Boolean? = null,
    val poster_image: TimepadPoster? = null,
)

@Serializable
private data class TimepadLocation(
    val address: String? = null,
    val city: String? = null,
    val coordinates: List<JsonElement>? = null,
    val latitude: JsonElement? = null,
    val longitude: JsonElement? = null,
)

@Serializable
private data class TimepadCategory(val name: String = "")

@Serializable
private data class TimepadPoster(
    val uploadcare_url: String? = null,
    val default_url: String? = null,
)
