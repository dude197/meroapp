package app.mero.ui.map

import app.mero.model.Event
import org.osmdroid.util.GeoPoint
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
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

    fun threshold(zoom: Double): Double = when {
        zoom >= 15 -> 0.001
        zoom >= 14 -> 0.004
        zoom >= 13 -> 0.012
        zoom >= 12 -> 0.035
        zoom >= 11 -> 0.08
        else -> 0.18
    }

    fun build(all: List<Event>, zoom: Double, selectedEventId: String? = null): List<DisplayItem> {
        val selected = all.firstOrNull { it.id == selectedEventId }
        val sorted = all.sortedWith(
            compareByDescending<Event> { it.isHot && it.status == "active" }
                .thenByDescending { it.isLive }
                .thenBy { it.startInstant() ?: Instant.MAX },
        )
        val exactGroups = sorted.filter { it.id != selectedEventId }.groupBy { it.lat to it.lng }.values
        val short = exactGroups.filter { group -> group.none { it.isLongRunning } }
        val long = exactGroups.filter { group -> group.any { it.isLongRunning } }
        val selectedGroups = (short.take(MAX_MARKERS - MAX_LONG_RUNNING) + long.take(MAX_LONG_RUNNING)).toMutableList()
        if (selectedGroups.size < MAX_MARKERS) {
            selectedGroups += (short + long).filter { it !in selectedGroups }.take(MAX_MARKERS - selectedGroups.size)
        }
        val display = selectedGroups.flatten()

        val threshold = threshold(zoom)
        val used = BooleanArray(display.size)
        val result = mutableListOf<DisplayItem>()
        for (i in display.indices) {
            if (used[i]) continue
            used[i] = true
            val group = mutableListOf(i)
            var centerLat = display[i].lat
            var centerLng = display[i].lng
            for (j in i + 1 until display.size) {
                if (used[j]) continue
                if (abs(centerLat - display[j].lat) < threshold && abs(centerLng - display[j].lng) < threshold) {
                    group += j
                    used[j] = true
                    centerLat = (centerLat * (group.size - 1) + display[j].lat) / group.size
                    centerLng = (centerLng * (group.size - 1) + display[j].lng) / group.size
                }
            }
            val events = group.map { display[it] }
            when {
                events.size == 1 -> result += DisplayItem.Single(events[0])
                zoom >= 14 -> result += DisplayItem.Multi(events, centerLat, centerLng)
                else -> result += DisplayItem.Cluster(events, centerLat, centerLng)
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
