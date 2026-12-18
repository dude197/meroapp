package app.mero.ui.map

import app.mero.model.Event

internal data class MapArea(val north: Double, val west: Double, val south: Double, val east: Double) {
    fun contains(event: Event): Boolean = event.lat in south..north &&
        if (west <= east) event.lng in west..east else event.lng >= west || event.lng <= east
}
