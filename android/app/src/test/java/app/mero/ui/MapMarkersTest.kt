package app.mero.ui

import app.mero.model.Event
import app.mero.ui.map.MapArea
import app.mero.ui.map.DisplayItem
import app.mero.ui.map.EventClusterer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class MapMarkersTest {
    @Test
    fun mapSelectionKeepsFiftyShortAndTenLongEvents() {
        val start = Instant.now().plus(1, ChronoUnit.DAYS)
        val short = List(65) { index ->
            event("short-$index", startAt = start.toString()).copy(lat = 55.0 + index * 0.01)
        }
        val long = List(12) { index ->
            event(
                "long-$index",
                tag = "Выставка",
                startAt = start.toString(),
                endAt = start.plus(8, ChronoUnit.DAYS).toString(),
            ).copy(lng = 37.0 + index * 0.01)
        }

        val selected = EventClusterer.build(short + long, 15.0).flatMap { item ->
            when (item) {
                is DisplayItem.Single -> listOf(item.event)
                is DisplayItem.Multi -> item.events
                is DisplayItem.Cluster -> item.events
            }
        }

        assertEquals(60, selected.size)
        assertEquals(50, selected.count { it.id.startsWith("short-") })
        assertEquals(10, selected.count { it.id.startsWith("long-") })
    }

    @Test
    fun onePlaceKeepsAllEventsEvenAboveMarkerQuota() {
        val events = List(100) { index -> event("same-$index") }

        val items = EventClusterer.build(events, zoom = 14.0)

        assertEquals(1, items.size)
        assertEquals(100, (items.single() as DisplayItem.Multi).events.size)
    }

    @Test
    fun selectedEventStaysSingleWhenOtherEventsCluster() {
        val events = List(3) { index -> event("same-$index") }

        val items = EventClusterer.build(events, zoom = 10.0, selectedEventId = "same-1")

        val selected = items.filterIsInstance<DisplayItem.Single>().single()
        assertEquals("same-1", selected.event.id)
        assertEquals(2, items.filterIsInstance<DisplayItem.Cluster>().single().events.size)
        assertEquals(3, items.sumOf { if (it is DisplayItem.Single) 1 else if (it is DisplayItem.Multi) it.events.size else (it as DisplayItem.Cluster).events.size })
    }

    @Test
    fun clusteringUsesRunningCentroidInsteadOfFirstPoint() {
        val events = listOf(
            event("a").copy(lat = 55.75, lng = 37.60),
            event("b").copy(lat = 55.75, lng = 37.6028),
            event("c").copy(lat = 55.75, lng = 37.6052),
            event("d").copy(lat = 55.75, lng = 37.6090),
        )

        val groups = EventClusterer.build(events, zoom = 14.0)

        assertEquals(2, groups.size)
        val group = groups.first() as DisplayItem.Multi
        assertEquals(listOf("a", "b", "c"), group.events.map { it.id })
        assertEquals(37.602666666, group.centerLng, 0.00001)
        assertEquals("d", (groups.last() as DisplayItem.Single).event.id)
    }

    @Test
    fun missingLocationNeverProducesFakeDistance() {
        assertEquals("—", distanceText(event("event"), null))
        assertTrue(distanceText(event("event"), UserLocation(55.75, 37.60)).endsWith("м"))
    }

    @Test
    fun dateFiltersUseRealEventDatesAndWeekend() {
        val monday = LocalDate.of(2026, 12, 14)
        val eventAt = { day: LocalDate ->
            event(day.toString()).copy(
                startAt = day.atStartOfDay(ZoneId.of("Europe/Moscow")).toInstant().toString(),
            )
        }

        assertTrue(matchesDateFilter(eventAt(monday), "Сегодня", monday))
        assertTrue(matchesDateFilter(eventAt(monday.plusDays(1)), "Завтра", monday))
        assertTrue(matchesDateFilter(eventAt(LocalDate.of(2026, 12, 19)), "Выходные", monday))
        assertTrue(matchesDateFilter(eventAt(LocalDate.of(2026, 12, 20)), "Выходные", monday))
        assertEquals(false, matchesDateFilter(eventAt(monday), "Выходные", monday))
        assertEquals("Завершено", eventStatusText(event("done").copy(status = "finished")))
        assertEquals("Отменено", eventStatusText(event("cancelled").copy(status = "cancelled")))
    }

    @Test
    fun nearbyPanelUsesDistanceThenDateWithLocation() {
        val later = Instant.now().plus(2, ChronoUnit.DAYS)
        val earlier = later.minus(1, ChronoUnit.DAYS)
        val events = listOf(
            event("far-early", startAt = earlier.toString()).copy(lat = 56.0),
            event("near-late", startAt = later.toString()).copy(lat = 55.751),
            event("near-early", startAt = earlier.toString()).copy(lat = 55.751),
        )

        val sorted = sortEventsForPanel(events, UserLocation(55.75, 37.60))

        assertEquals(listOf("near-early", "near-late", "far-early"), sorted.map { it.id })
    }

    @Test
    fun nearbyPanelUsesDateWithoutLocation() {
        val later = Instant.now().plus(2, ChronoUnit.DAYS)
        val earlier = later.minus(1, ChronoUnit.DAYS)
        val events = listOf(
            event("later", startAt = later.toString()),
            event("invalid", startAt = "unknown"),
            event("earlier", startAt = earlier.toString()),
        )

        val sorted = sortEventsForPanel(events, null)

        assertEquals(listOf("earlier", "later", "invalid"), sorted.map { it.id })
    }

    @Test
    fun categoriesCombineWithFreeSearchAndRadius() {
        val events = listOf(
            event("Джаз", "Концерт"), event("Джаз в кино", "Кино"),
            event("Джаз для всех", "Лекция"), event("Джаз за городом").copy(lat = 58.0),
            event("Джаз клуб").copy(isFree = false), event("Опера"),
        )
        val filters = EventFilters("джаз", setOf("Концерты", "Кино"), free = true, radius = 2)
        assertEquals(4, filters.count)
        assertEquals(events.take(2), filters.applyTo(events, UserLocation(55.75, 37.60)))
    }

    @Test
    fun nowRequiresAnActiveEventWithinItsInterval() {
        val now = Instant.parse("2026-12-18T12:00:00Z")
        val current = event("live", startAt = now.toString(), endAt = now.plusSeconds(60).toString())
        val finished = current.copy(startAt = now.minusSeconds(60).toString(), endAt = now.toString())
        val events = listOf(current, finished, current.copy(status = "cancelled"), current.copy(endAt = null))
        assertEquals(listOf(current), EventFilters(date = "Сейчас").applyTo(events, null, now))
        assertTrue(eventIsPast(finished, now))
        assertTrue(!eventIsPast(current, now))
    }

    @Test
    fun timepadButtonOnlyUsesTimepadLinks() {
        val link = "https://example.timepad.ru/event/123/"
        assertEquals(link, timepadLink(link))
        assertEquals(null, timepadLink("https://timepad.ru.example.org/event/123/"))
        assertEquals(null, timepadLink(null))
    }

    @Test
    fun eventCounterUsesRussianPluralForms() {
        assertEquals("1 событие", eventCountLabel(1))
        assertEquals("112 событий", eventCountLabel(112))
        assertEquals("23 события", eventCountLabel(23))
    }

    @Test
    fun nearbyMarkersRemainSeparatedAfterCentroidMoves() {
        val events = List(48) { i ->
            event("pin-$i").copy(lat = 55.75 + i / 8 * 0.002, lng = 37.60 + i % 8 * 0.003)
        }
        for (zoom in listOf(12.0, 13.5, 14.0, 16.0)) {
            val world = 256 * Math.pow(2.0, zoom)
            val groups = EventClusterer.build(events, zoom, worldDp = world)
            val points = groups.map {
                when (it) {
                    is DisplayItem.Single -> it.event.lat to it.event.lng
                    is DisplayItem.Cluster -> it.centerLat to it.centerLng
                    is DisplayItem.Multi -> it.centerLat to it.centerLng
                }
            }
            points.forEachIndexed { index, (lat, lng) ->
                points.drop(index + 1).forEach { (lat2, lng2) ->
                    assertTrue(EventClusterer.separation(lat, lng, lat2, lng2, world) >= app.mero.ui.map.MarkerSizes.spacing(zoom))
                }
            }
        }
    }

    @Test
    fun timepadPostersUseHttpsAndSizedPreviews() {
        val path = "//ucare.timepad.ru/f4c0258c-a16b-4e42-82fb-dbc99282b461/"
        assertEquals("https:${path}-/preview/360x360/", posterUrl(path, true))
        assertEquals("https:${path}-/preview/1200x900/", posterUrl("http:$path"))
        assertEquals("https://example.org/a.png", posterUrl("https://example.org/a.png"))
        assertEquals(null, posterUrl(""))
    }

    @Test
    fun visibleAreaIncludesEdgesAndRejectsEventsOutside() {
        val area = MapArea(55.8, 37.5, 55.7, 37.7)
        val center = event("center")
        val edge = event("edge").copy(lat = 55.8, lng = 37.5)
        val north = event("north").copy(lat = 55.81)
        val east = event("east").copy(lng = 37.71)
        assertEquals(listOf(center, edge), listOf(center, edge, north, east).filter(area::contains))
    }

    @Test
    fun viewportCanCrossDateLine() {
        val area = MapArea(60.0, 170.0, 50.0, -170.0)
        assertTrue(area.contains(event("west").copy(lng = 179.0)))
        assertTrue(area.contains(event("east").copy(lng = -179.0)))
        assertTrue(!area.contains(event("outside")))
    }

    @Test
    fun moscowMidnightUsesLocalDateAndEndIsExclusive() {
        val now = Instant.parse("2026-12-18T21:00:00Z")
        val item = event("tp_1", startAt = now.toString(), endAt = now.plusSeconds(18000).toString())
        assertEquals("19.12 00:00", eventTime(item))
        assertEquals(listOf(item), EventFilters(date = "Сегодня").applyTo(listOf(item), null, now))
        assertEquals(listOf(item), EventFilters(date = "Завтра").applyTo(listOf(item), null, now.minusSeconds(1)))
        assertTrue(item.happeningAt(now.plusSeconds(17999)))
        assertTrue(EventFilters().applyTo(listOf(item), null, now.plusSeconds(18000)).isEmpty())
    }

    @Test
    fun overnightEventsRemainVisibleUntilEnd() {
        val now = Instant.parse("2026-12-18T21:00:00Z")
        val item = event("overnight", startAt = now.minusSeconds(7200).toString(), endAt = now.plusSeconds(3600).toString())
        assertTrue(matchesDateFilter(item, "Сегодня", LocalDate.of(2026, 12, 19)))
        assertTrue(!matchesDateFilter(item.copy(endAt = now.toString()), "Сегодня", LocalDate.of(2026, 12, 19)))
    }

    @Test
    fun unknownDurationExpiresAfterSixHoursWithoutClaimingLive() {
        val now = Instant.parse("2026-12-18T12:00:00Z")
        val item = event("unknown", startAt = now.toString())
        assertTrue(item.availableAt(now.plusSeconds(21599)))
        assertTrue(!item.happeningAt(now))
        assertTrue(eventIsPast(item, now.plusSeconds(21600)))
        assertTrue(!item.copy(status = "cancelled").availableAt(now))
        assertTrue(!item.copy(startAt = "bad").availableAt(now))
    }

    @Test
    fun upcomingStartsPrecedeOngoingEventsAndLiveLabelShowsLocalEnd() {
        val now = Instant.parse("2026-12-18T17:00:00Z")
        val live = event("live", startAt = now.minusSeconds(7200).toString(), endAt = now.plusSeconds(1800).toString())
        val soon = event("soon", startAt = now.plusSeconds(60).toString())
        val later = event("later", startAt = now.plusSeconds(1200).toString())
        assertEquals(listOf(soon, later, live), byNextStart(listOf(live, later, soon), now))
        assertEquals("20:30", eventEnding(live, now))
    }

    private fun event(
        id: String,
        tag: String = "Концерт",
        startAt: String = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
        endAt: String? = null,
    ) = Event(
        id = id,
        title = id,
        tag = tag,
        lat = 55.75,
        lng = 37.60,
        city = "Москва",
        startAt = startAt,
        endAt = endAt,
        createdByAdminId = "admin",
        createdAt = startAt,
    )
}
