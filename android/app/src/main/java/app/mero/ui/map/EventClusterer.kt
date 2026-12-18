package app.mero.ui.map

import app.mero.model.Event
import org.osmdroid.util.GeoPoint
import java.time.Duration
import java.time.Instant
import kotlin.math.asinh
import kotlin.math.pow
import kotlin.math.tan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface DisplayItem {
    data class Single(val event: Event) : DisplayItem
    data class Multi(val events: List<Event>, val centerLat: Double, val centerLng: Double) : DisplayItem
    data class Cluster(val events: List<Event>, val centerLat: Double, val centerLng: Double) : DisplayItem
}

val Event.isLive: Boolean
    get() {
        val now = Instant.now()
        if (now.isBefore(startInstant() ?: return false)) return false
        if (now.isAfter(startInstant()!!.plus(Duration.ofHours(4)))) return false
        val end = endAt?.let { value -> runCatching { Instant.parse(value) }.getOrNull() }
            ?: startInstant()!!.plus(Duration.ofHours(3))
        return status == "active" && now.isBefore(end)
    }

val Event.isLongRunning: Boolean
    get() {
        val start = startInstant() ?: return false
        val end = endAt?.let { value -> runCatching { Instant.parse(value) }.getOrNull() } ?: return false
        return Duration.between(start, end).toDays() >= 7
    }

fun Event.startInstant(): Instant? = runCatching { Instant.parse(startAt) }.getOrNull()

object EventClusterer {
    const val MAX_MARKERS = 60
    const val MAX_LONG_RUNNING = 10

    private class Group(val events: MutableList<Event>, var lat: Double, var lng: Double) {
        fun merge(other: Group) {
            val weight = other.events.size.toDouble() / (events.size + other.events.size)
            lat += (other.lat - lat) * weight
            lng += (other.lng - lng) * weight
            events.addAll(other.events)
        }
    }

    // Web Mercator distances in screen dp, independent of the current pan position.
    internal fun separation(lat: Double, lng: Double, otherLat: Double, otherLng: Double, worldDp: Double): Double {
        fun mercator(value: Double) = asinh(tan(Math.toRadians(value.coerceIn(-85.05113, 85.05113))))
        val dx = Math.toRadians(lng - otherLng)
        val dy = mercator(lat) - mercator(otherLat)
        return Math.hypot(dx, dy) * worldDp / (2 * Math.PI)
    }

    fun build(
        all: List<Event>,
        zoom: Double,
        selectedEventId: String? = null,
        worldDp: Double = 256.0 * 2.0.pow(zoom),
    ): List<DisplayItem> {
        return arrange(places(all, selectedEventId), zoom, all.firstOrNull { it.id == selectedEventId }, worldDp)
    }

    internal fun places(all: List<Event>, selectedEventId: String?): List<List<Event>> {
        val live = all.filter { it.isLive }.mapTo(mutableSetOf()) { it.id }
        val sorted = all.sortedWith(
            compareByDescending<Event> { it.isHot && it.status == "active" }
                .thenByDescending { it.id in live }
                .thenBy { it.startAt },
        )
        val exactGroups = sorted.filter { it.id != selectedEventId }.groupBy { it.lat to it.lng }.values
        val short = exactGroups.filter { group -> group.none { it.isLongRunning } }
        val long = exactGroups.filter { group -> group.any { it.isLongRunning } }
        val selectedGroups = (short.take(MAX_MARKERS - MAX_LONG_RUNNING) + long.take(MAX_LONG_RUNNING)).toMutableList()
        if (selectedGroups.size < MAX_MARKERS) {
            selectedGroups += (short + long).filter { it !in selectedGroups }.take(MAX_MARKERS - selectedGroups.size)
        }
        return selectedGroups
    }

    internal fun arrange(selectedGroups: List<List<Event>>, zoom: Double, selected: Event?, worldDp: Double): List<DisplayItem> {
        val groups = mutableListOf<Group>()
        val spacing = MarkerSizes.spacing(zoom)
        for (place in selectedGroups) {
            val incoming = Group(place.toMutableList(), place.first().lat, place.first().lng)
            var slot = groups.size
            // A moved centroid can collide with an earlier neighbour. Recheck after each merge.
            while (true) {
                val index = groups.indexOfFirst {
                    separation(it.lat, it.lng, incoming.lat, incoming.lng, worldDp) < spacing
                }
                if (index < 0) break
                val neighbour = groups.removeAt(index)
                slot = minOf(index, slot)
                incoming.merge(neighbour)
            }
            groups.add(slot, incoming)
        }
        val rank = selectedGroups.flatten().mapIndexed { index, event -> event.id to index }.toMap()
        val result = groups.mapTo(mutableListOf<DisplayItem>()) { group ->
            val events = group.events.sortedBy { rank[it.id] }
            when {
                events.size == 1 -> DisplayItem.Single(events.first())
                zoom >= 14 && (zoom >= 18 || events.all { it.lat == group.lat && it.lng == group.lng }) ->
                    DisplayItem.Multi(events, group.lat, group.lng)
                zoom >= 14 && events.all {
                    separation(group.lat, group.lng, it.lat, it.lng, worldDp) < 48
                } -> DisplayItem.Multi(events, group.lat, group.lng)
                else -> DisplayItem.Cluster(events, group.lat, group.lng)
            }
        }
        if (selected != null) result += DisplayItem.Single(selected)
        return result
    }
}

fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val firstLat = Math.toRadians(lat1)
    val secondLat = Math.toRadians(lat2)
    val dLat = secondLat - firstLat
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) + cos(firstLat) * cos(secondLat) * sin(dLng / 2) * sin(dLng / 2)
    return 6_371_000 * 2 * atan2(sqrt(a), sqrt(1 - a))
}

fun DisplayItem.center(): GeoPoint = when (this) {
    is DisplayItem.Single -> GeoPoint(event.lat, event.lng)
    is DisplayItem.Multi -> GeoPoint(centerLat, centerLng)
    is DisplayItem.Cluster -> GeoPoint(centerLat, centerLng)
}
