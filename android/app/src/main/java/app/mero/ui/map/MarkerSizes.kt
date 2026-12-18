package app.mero.ui.map

object MarkerSizes {
    fun base(zoom: Double): Float = when {
        zoom >= 15 -> 40f
        zoom >= 13 -> 36f
        zoom >= 11 -> 32f
        else -> 28f
    }

    fun spacing(zoom: Double) = base(zoom) + 18f
}
