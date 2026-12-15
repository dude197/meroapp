package app.mero.ui

import app.mero.model.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class MapMarkersTest {
    @Test
    fun mapSelectionKeepsFiftyShortAndTenLongEvents() {
        val start = Instant.now().plus(1, ChronoUnit.DAYS)
        val short = List(65) { index -> event("short-$index", startAt = start.toString()) }
        val long = List(12) { index ->
            event(
                "long-$index",
                tag = "Выставка",
                startAt = start.toString(),
                endAt = start.plus(8, ChronoUnit.DAYS).toString(),
            )
        }

        val selected = selectMapEvents(short + long)

        assertEquals(60, selected.size)
        assertEquals(50, selected.count { it.id.startsWith("short-") })
        assertEquals(10, selected.count { it.id.startsWith("long-") })
    }

    @Test
    fun clusteringUsesRunningCentroidInsteadOfFirstPoint() {
        val events = listOf(
            event("a").copy(lat = 55.75, lng = 37.60),
            event("b").copy(lat = 55.75, lng = 37.6028),
            event("c").copy(lat = 55.75, lng = 37.6052),
            event("d").copy(lat = 55.75, lng = 37.6090),
        )

        val groups = clusterEvents(events, zoom = 14.0)

        assertEquals(2, groups.size)
        assertEquals(listOf("a", "b", "c"), groups.first().events.map { it.id })
        assertEquals(37.602666666, groups.first().center.longitude, 0.00001)
        assertEquals("d", groups.last().events.single().id)
    }

    @Test
    fun missingLocationNeverProducesFakeDistance() {
        assertEquals("—", distanceText(event("event"), null))
        assertTrue(distanceText(event("event"), UserLocation(55.75, 37.60)).endsWith("м"))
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
