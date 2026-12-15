package app.mero.ui.map

import app.mero.model.Event

object MarkerSizes {
    fun base(zoom: Double): Float = when {
        zoom >= 15 -> 44f
        zoom >= 13 -> 38f
        zoom >= 11 -> 32f
        zoom >= 9 -> 28f
        else -> 22f
    }

    fun of(event: Event, zoom: Double, live: Boolean = event.isLive): Float = when {
        zoom >= 15 -> if (event.isHot) 96f else if (live) 76f else 44f
        zoom >= 13 -> if (event.isHot) 78f else if (live) 66f else 38f
        zoom >= 11 -> if (event.isHot) 64f else if (live) 56f else 32f
        zoom >= 9 -> if (live) 36f else 28f
        else -> 22f
    }
}
