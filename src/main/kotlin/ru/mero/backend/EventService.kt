package ru.mero.backend

import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNotNull
import org.jetbrains.exposed.sql.SqlExpressionBuilder.plus
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.Transaction
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.count
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.or
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class EventQuery(
    val city: String? = null,
    val tag: String? = null,
    val query: String? = null,
    val isFree: Boolean? = null,
    val hot: Boolean = false,
    val includePast: Boolean = false,
    val lat: Double? = null,
    val lng: Double? = null,
    val radiusKm: Double? = null,
    val limit: Int = 50,
    val offset: Int = 0,
)

class EventService {
    suspend fun list(query: EventQuery): List<EventDto> {
        if (query.limit !in 1..100) badRequest("limit должен быть от 1 до 100")
        if (query.offset < 0) badRequest("offset не может быть отрицательным")
        if ((query.lat == null) != (query.lng == null)) badRequest("Для геопоиска нужны параметры lat и lng")
        if (query.lat != null && (!query.lat.isFinite() || query.lat !in -90.0..90.0)) {
            badRequest("Широта должна быть от -90 до 90")
        }
        if (query.lng != null && (!query.lng.isFinite() || query.lng !in -180.0..180.0)) {
            badRequest("Долгота должна быть от -180 до 180")
        }
        if (query.radiusKm != null && (!query.radiusKm.isFinite() || query.radiusKm <= 0 || query.lat == null)) {
            badRequest("Для radiusKm нужны lat и lng, а радиус должен быть больше нуля")
        }
        val now = Instant.now()
        val search = query.query?.trim()?.takeIf { it.isNotEmpty() }
        return dbQuery {
            val rows = Events.selectAll()
                .where {
                    (Events.status eq EventStatus.active.name) and
                        (Events.moderationStatus eq ModerationStatus.approved.name)
                }
                .toList()
            val counts = participantCounts(rows.map { it[Events.id] })
            rows.map { it.toEventDto(counts[it[Events.id]] ?: 0) }
                .asSequence()
                .filter { query.city == null || it.city.equals(query.city, ignoreCase = true) }
                .filter { query.tag == null || it.tag.equals(query.tag, ignoreCase = true) }
                .filter { query.isFree == null || it.isFree == query.isFree }
                .filter { !query.hot || it.isHot }
                .filter { event ->
                    search == null || listOfNotNull(
                        event.title,
                        event.description,
                        event.address,
                    ).any { it.contains(search, ignoreCase = true) }
                }
                .filter { event ->
                    query.includePast || Instant.parse(event.endAt ?: Instant.parse(event.startAt).plus(6, ChronoUnit.HOURS).toString()).isAfter(now)
                }
                .filter { event ->
                    query.radiusKm == null || haversineKm(query.lat!!, query.lng!!, event.lat, event.lng) <= query.radiusKm
                }
                .sortedWith(
                    compareByDescending<EventDto> { it.isHot }
                        .thenByDescending { it.priority }
                        .thenBy { Instant.parse(it.startAt) },
                )
                .drop(query.offset)
                .take(query.limit)
                .toList()
        }
    }

    suspend fun listForAdmin(status: EventStatus? = null): List<EventDto> = dbQuery {
        val query = if (status == null) {
            Events.selectAll()
        } else {
            Events.selectAll().where { Events.status eq status.name }
        }
        val rows = query.orderBy(Events.createdAt to SortOrder.DESC).toList()
        val counts = participantCounts(rows.map { it[Events.id] })
        rows.map { it.toEventDto(counts[it[Events.id]] ?: 0) }
    }

    suspend fun getById(id: UUID): EventDto = dbQuery {
        val row = Events.selectAll().where { Events.id eq id }.singleOrNull() ?: notFound("Событие не найдено")
        row.toEventDto(participantCounts(listOf(id))[id] ?: 0)
    }

    suspend fun create(adminId: UUID, request: EventRequest): EventDto {
        val data = validate(request)
        val id = UUID.randomUUID()
        val now = Instant.now()
        return dbQuery {
            Events.insert {
                it[Events.id] = id
                it[title] = data.title
                it[description] = data.description
                it[emoji] = data.emoji
                it[tag] = data.tag
                it[lat] = request.lat
                it[lng] = request.lng
                it[address] = data.address
                it[city] = data.city
                it[startAt] = data.startAt
                it[endAt] = data.endAt
                it[maxParticipants] = request.maxParticipants
                it[isFree] = request.isFree
                it[price] = data.price
                it[photoUrl] = request.photoUrl.nullIfBlank()
                it[status] = request.status.name
                it[isHot] = request.isHot
                it[priority] = request.priority
                it[ageMin] = request.ageMin
                it[createdByAdminId] = adminId
                it[createdAt] = now
                it[updatedAt] = now
            }
            createNotification(
                userId = adminId,
                title = "Событие создано",
                body = data.title,
                eventId = id,
                createdAt = now,
            )
            Events.selectAll().where { Events.id eq id }.single().toEventDto()
        }
    }

    suspend fun update(id: UUID, request: EventRequest): EventDto {
        val data = validate(request)
        return dbQuery {
            val old = Events.selectAll().where { Events.id eq id }.forUpdate().singleOrNull() ?: notFound("Событие не найдено")
            val participants = participantCounts(listOf(id))[id] ?: 0
            if (request.maxParticipants in 1 until participants) {
                conflict("Лимит участников меньше числа уже записанных: $participants")
            }
            Events.update({ Events.id eq id }) {
                it[title] = data.title
                it[description] = data.description
                it[emoji] = data.emoji
                it[tag] = data.tag
                it[lat] = request.lat
                it[lng] = request.lng
                it[address] = data.address
                it[city] = data.city
                it[startAt] = data.startAt
                it[endAt] = data.endAt
                it[maxParticipants] = request.maxParticipants
                it[isFree] = request.isFree
                it[price] = data.price
                it[photoUrl] = request.photoUrl.nullIfBlank()
                it[status] = request.status.name
                it[isHot] = request.isHot
                it[priority] = request.priority
                it[ageMin] = request.ageMin
                it[updatedAt] = Instant.now()
            }
            val meaningfulChange = old[Events.title] != data.title ||
                old[Events.description] != data.description ||
                old[Events.address] != data.address ||
                old[Events.startAt] != data.startAt ||
                old[Events.endAt] != data.endAt ||
                old[Events.lat] != request.lat ||
                old[Events.lng] != request.lng ||
                old[Events.status] != request.status.name
            if (meaningfulChange) {
                val participantIds = EventParticipants.selectAll().where {
                    (EventParticipants.eventId eq id) and EventParticipants.leftAt.isNull()
                }.map { it[EventParticipants.userId] }
                val title = when (request.status) {
                    EventStatus.cancelled -> "Событие отменено"
                    EventStatus.finished -> "Событие завершено"
                    else -> "Событие обновлено"
                }
                participantIds.forEach { participantId ->
                    createNotification(participantId, title, data.title, id)
                }
            }
            if (request.maxParticipants == 0 || request.maxParticipants > participants) promoteWaitlist(id)
            val updatedParticipants = participantCounts(listOf(id))[id] ?: 0
            Events.selectAll().where { Events.id eq id }.single().toEventDto(updatedParticipants)
        }
    }

    suspend fun delete(id: UUID) = dbQuery {
        val event = Events.selectAll().where { Events.id eq id }.singleOrNull()
            ?: notFound("Событие не найдено")
        val participantIds = EventParticipants.selectAll().where {
            (EventParticipants.eventId eq id) and EventParticipants.leftAt.isNull()
        }.map { it[EventParticipants.userId] }
        participantIds.forEach { participantId ->
            createNotification(participantId, "Событие удалено", event[Events.title])
        }
        Events.deleteWhere { Events.id eq id }
    }

    suspend fun moderate(id: UUID, adminId: UUID, request: ModerateEventRequest): EventDto {
        if (request.comment != null && request.comment.length > 1000) {
            badRequest("Комментарий модерации не может быть длиннее 1000 символов")
        }
        return dbQuery {
            val event = Events.selectAll().where { Events.id eq id }.forUpdate().singleOrNull()
                ?: notFound("Событие не найдено")
            val now = Instant.now()
            Events.update({ Events.id eq id }) {
                it[moderationStatus] = request.status.name
                it[moderationComment] = request.comment.nullIfBlank()
                it[moderatedBy] = adminId
                it[moderatedAt] = now
                it[updatedAt] = now
            }
            val participantIds = EventParticipants.selectAll().where {
                (EventParticipants.eventId eq id) and EventParticipants.leftAt.isNull()
            }.map { it[EventParticipants.userId] }
            participantIds.forEach { participantId ->
                createNotification(
                    participantId,
                    if (request.status == ModerationStatus.rejected) "Событие скрыто модератором" else "Событие восстановлено",
                    request.comment.nullIfBlank() ?: event[Events.title],
                    id,
                    now,
                )
            }
            Events.selectAll().where { Events.id eq id }.single()
                .toEventDto(participantCounts(listOf(id))[id] ?: 0)
        }
    }

    suspend fun join(eventId: UUID, userId: UUID): EventDto = dbQuery {
        val event = Events.selectAll().where { Events.id eq eventId }.forUpdate().singleOrNull()
            ?: notFound("Событие не найдено")
        if (event[Events.status] != EventStatus.active.name ||
            event[Events.moderationStatus] != ModerationStatus.approved.name
        ) conflict("На это событие нельзя записаться")
        val now = Instant.now()
        val effectiveEnd = event[Events.endAt] ?: event[Events.startAt].plus(6, ChronoUnit.HOURS)
        if (!effectiveEnd.isAfter(now)) conflict("Событие уже завершилось")
        val ageMin = event[Events.ageMin]
        if (ageMin > 0) {
            val age = Users.selectAll().where { Users.id eq userId }.single()[Users.age]
                ?: conflict("Укажите возраст в профиле перед записью на событие")
            if (age < ageMin) forbidden("Минимальный возраст участника — $ageMin лет")
        }
        val participation = EventParticipants.selectAll().where {
            (EventParticipants.eventId eq eventId) and (EventParticipants.userId eq userId)
        }.singleOrNull()
        val isParticipating = participation != null && participation[EventParticipants.leftAt] == null
        val participants = participantCounts(listOf(eventId))[eventId] ?: 0
        if (!isParticipating && event[Events.maxParticipants] > 0 && participants >= event[Events.maxParticipants]) {
            conflict("Все места на событие уже заняты")
        }
        if (!isParticipating) {
            if (participation == null) {
                EventParticipants.insert {
                    it[EventParticipants.eventId] = eventId
                    it[EventParticipants.userId] = userId
                    it[createdAt] = now
                }
                Users.update({ Users.id eq userId }) { it[Users.meetings] = Users.meetings + 1 }
            } else {
                EventParticipants.update({
                    (EventParticipants.eventId eq eventId) and (EventParticipants.userId eq userId)
                }) { it[leftAt] = null }
            }
            WaitlistEntries.deleteWhere {
                (WaitlistEntries.eventId eq eventId) and (WaitlistEntries.userId eq userId)
            }
            createNotification(
                userId = userId,
                title = "Вы идёте на событие!",
                body = event[Events.title],
                eventId = eventId,
                createdAt = now,
            )
        }
        event.toEventDto(participants + if (isParticipating) 0 else 1)
    }

    suspend fun leave(eventId: UUID, userId: UUID) = dbQuery {
        val event = Events.selectAll().where { Events.id eq eventId }.forUpdate().singleOrNull()
            ?: notFound("Событие не найдено")
        val updated = EventParticipants.update({
            (EventParticipants.eventId eq eventId) and
                (EventParticipants.userId eq userId) and EventParticipants.leftAt.isNull()
        }) { it[leftAt] = Instant.now() }
        if (updated > 0) {
            createNotification(userId, "Запись отменена", event[Events.title], eventId)
            promoteWaitlist(eventId)
        }
    }

    suspend fun joinWaitlist(eventId: UUID, userId: UUID): WaitlistStatusDto = dbQuery {
        val event = Events.selectAll().where { Events.id eq eventId }.forUpdate().singleOrNull()
            ?: notFound("Событие не найдено")
        if (event[Events.status] != EventStatus.active.name ||
            event[Events.moderationStatus] != ModerationStatus.approved.name
        ) conflict("Лист ожидания недоступен")
        val effectiveEnd = event[Events.endAt] ?: event[Events.startAt].plus(6, ChronoUnit.HOURS)
        if (!effectiveEnd.isAfter(Instant.now())) conflict("Событие уже завершилось")
        val ageMin = event[Events.ageMin]
        if (ageMin > 0) {
            val age = Users.selectAll().where { Users.id eq userId }.single()[Users.age]
                ?: conflict("Укажите возраст в профиле перед записью на событие")
            if (age < ageMin) forbidden("Минимальный возраст участника — $ageMin лет")
        }
        val participation = EventParticipants.selectAll().where {
            (EventParticipants.eventId eq eventId) and
                (EventParticipants.userId eq userId) and EventParticipants.leftAt.isNull()
        }.singleOrNull()
        if (participation != null) conflict("Вы уже записаны на событие")
        val participants = participantCounts(listOf(eventId))[eventId] ?: 0
        if (event[Events.maxParticipants] == 0 || participants < event[Events.maxParticipants]) {
            conflict("На событие есть свободные места, используйте обычную запись")
        }
        WaitlistEntries.insertIgnore {
            it[WaitlistEntries.eventId] = eventId
            it[WaitlistEntries.userId] = userId
            it[createdAt] = Instant.now()
        }
        waitlistStatus(eventId, userId)
    }

    suspend fun leaveWaitlist(eventId: UUID, userId: UUID) = dbQuery {
        Events.selectAll().where { Events.id eq eventId }.singleOrNull() ?: notFound("Событие не найдено")
        WaitlistEntries.deleteWhere {
            (WaitlistEntries.eventId eq eventId) and (WaitlistEntries.userId eq userId)
        }
    }

    private fun Transaction.promoteWaitlist(eventId: UUID) {
        val event = Events.selectAll().where { Events.id eq eventId }.forUpdate().singleOrNull() ?: return
        if (event[Events.status] != EventStatus.active.name) return
        while (true) {
            val participants = participantCounts(listOf(eventId))[eventId] ?: 0
            val capacity = event[Events.maxParticipants]
            if (capacity > 0 && participants >= capacity) return
            val next = WaitlistEntries.selectAll().where { WaitlistEntries.eventId eq eventId }
                .orderBy(WaitlistEntries.createdAt to SortOrder.ASC).firstOrNull() ?: return
            val userId = next[WaitlistEntries.userId]
            val now = Instant.now()
            val participation = EventParticipants.selectAll().where {
                (EventParticipants.eventId eq eventId) and (EventParticipants.userId eq userId)
            }.singleOrNull()
            if (participation == null) {
                EventParticipants.insert {
                    it[EventParticipants.eventId] = eventId
                    it[EventParticipants.userId] = userId
                    it[createdAt] = now
                }
                Users.update({ Users.id eq userId }) { it[Users.meetings] = Users.meetings + 1 }
            } else {
                EventParticipants.update({
                    (EventParticipants.eventId eq eventId) and (EventParticipants.userId eq userId)
                }) { it[leftAt] = null }
            }
            WaitlistEntries.deleteWhere {
                (WaitlistEntries.eventId eq eventId) and (WaitlistEntries.userId eq userId)
            }
            createNotification(userId, "Место освободилось", event[Events.title], eventId, now)
        }
    }

    private fun Transaction.waitlistStatus(eventId: UUID, userId: UUID): WaitlistStatusDto {
        val entries = WaitlistEntries.selectAll().where { WaitlistEntries.eventId eq eventId }
            .orderBy(WaitlistEntries.createdAt to SortOrder.ASC).toList()
        val position = entries.indexOfFirst { it[WaitlistEntries.userId] == userId }
        if (position < 0) notFound("Вы не находитесь в листе ожидания")
        return WaitlistStatusDto(eventId.toString(), position + 1)
    }

    suspend fun forUser(userId: UUID): List<EventDto> = dbQuery {
        val rows = (EventParticipants innerJoin Events).selectAll()
            .where { (EventParticipants.userId eq userId) and EventParticipants.leftAt.isNull() }
            .orderBy(Events.startAt)
            .toList()
        val counts = participantCounts(rows.map { it[Events.id] })
        rows.map { it.toEventDto(counts[it[Events.id]] ?: 0) }
    }

    suspend fun processScheduledEvents(now: Instant = Instant.now()) = dbQuery {
        val finished = Events.selectAll().where {
            (Events.status eq EventStatus.active.name) and (
                (Events.endAt.isNotNull() and (Events.endAt lessEq now)) or
                    (Events.endAt.isNull() and (Events.startAt lessEq now.minus(6, ChronoUnit.HOURS)))
                )
        }.toList()
        finished.forEach { event ->
            val eventId = event[Events.id]
            Events.update({ Events.id eq eventId }) {
                it[status] = EventStatus.finished.name
                it[updatedAt] = now
            }
            EventParticipants.selectAll().where {
                (EventParticipants.eventId eq eventId) and EventParticipants.leftAt.isNull()
            }.forEach { participant ->
                createNotification(
                    participant[EventParticipants.userId],
                    "Событие завершено",
                    event[Events.title],
                    eventId,
                    now,
                )
            }
            WaitlistEntries.deleteWhere { WaitlistEntries.eventId eq eventId }
        }

        val registrations = (EventParticipants innerJoin Events).selectAll().where {
            EventParticipants.leftAt.isNull() and (Events.status eq EventStatus.active.name)
        }.toList()
        registrations.forEach { registration ->
            val untilStart = java.time.Duration.between(now, registration[Events.startAt])
            val reminder = when {
                !untilStart.isNegative && untilStart <= java.time.Duration.ofHours(1) ->
                    "hour" to "Событие начнётся в течение часа"
                !untilStart.isNegative && untilStart <= java.time.Duration.ofHours(24) ->
                    "day" to "Событие начнётся в течение суток"
                else -> null
            }
            if (reminder != null) {
                val eventId = registration[Events.id]
                val userId = registration[EventParticipants.userId]
                val inserted = EventReminders.insertIgnore {
                    it[EventReminders.eventId] = eventId
                    it[EventReminders.userId] = userId
                    it[type] = reminder.first
                    it[sentAt] = now
                }
                if (inserted.insertedCount > 0) {
                    createNotification(
                        userId,
                        "Напоминание о событии",
                        "${registration[Events.title]} — ${reminder.second}",
                        eventId,
                        now,
                    )
                }
            }
        }
    }

    private fun Transaction.participantCounts(ids: List<UUID>): Map<UUID, Int> {
        if (ids.isEmpty()) return emptyMap()
        val count = EventParticipants.userId.count()
        return EventParticipants.select(EventParticipants.eventId, count)
            .where { (EventParticipants.eventId inList ids.distinct()) and EventParticipants.leftAt.isNull() }
            .groupBy(EventParticipants.eventId)
            .associate { it[EventParticipants.eventId] to it[count].toInt() }
    }

    private fun validate(request: EventRequest): ValidatedEvent {
        val title = request.title.trim()
        val city = request.city.trim()
        if (title.length !in 2..200) badRequest("Название должно содержать от 2 до 200 символов")
        if (city.isBlank() || city.length > 100) badRequest("Укажите город")
        if (request.emoji.length > 32) badRequest("Обозначение иконки не может быть длиннее 32 символов")
        if (request.tag.trim().length > 50) badRequest("Категория не может быть длиннее 50 символов")
        if (request.address != null && request.address.trim().length > 300) badRequest("Адрес не может быть длиннее 300 символов")
        if (!request.lat.isFinite() || request.lat !in -90.0..90.0) badRequest("Широта должна быть от -90 до 90")
        if (!request.lng.isFinite() || request.lng !in -180.0..180.0) badRequest("Долгота должна быть от -180 до 180")
        if (request.maxParticipants < 0) badRequest("Лимит участников не может быть отрицательным")
        if (request.ageMin !in 0..120) badRequest("Минимальный возраст должен быть от 0 до 120")
        if (request.price != null && (!request.price.isFinite() || request.price < 0)) {
            badRequest("Цена не может быть отрицательной")
        }
        if (request.price != null && request.price > 99_999_999.99) badRequest("Цена превышает допустимый предел")
        val startAt = parseInstant(request.startAt, "startAt")
        val endAt = request.endAt.nullIfBlank()?.let { parseInstant(it, "endAt") }
        if (endAt != null && !endAt.isAfter(startAt)) badRequest("Окончание события должно быть позже начала")
        return ValidatedEvent(
            title = title,
            description = request.description.nullIfBlank(),
            emoji = request.emoji.ifBlank { "event" },
            tag = request.tag.trim().ifEmpty { "Событие" },
            address = request.address.nullIfBlank(),
            city = city,
            startAt = startAt,
            endAt = endAt,
            price = request.price?.let { BigDecimal.valueOf(it) },
        )
    }

    private data class ValidatedEvent(
        val title: String,
        val description: String?,
        val emoji: String,
        val tag: String,
        val address: String?,
        val city: String,
        val startAt: Instant,
        val endAt: Instant?,
        val price: BigDecimal?,
    )

    private fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadius = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        return earthRadius * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
