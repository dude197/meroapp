package app.mero.ui.map

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.doOnLayout
import app.mero.R
import app.mero.ui.categoryIcons
import app.mero.ui.categoryOf
import app.mero.ui.eventPriceDetails
import app.mero.model.Event
import app.mero.ui.eventDateTime
import app.mero.ui.posterUrl
import coil.load
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

class CalloutController(
    private val mapView: View,
    private val callout: View,
    private val density: Float,
    private val zoom: () -> Double,
    private val project: (GeoPoint) -> android.graphics.Point,
) {
    constructor(map: MapView, callout: View, density: Float) : this(
        map, callout, density, { map.zoomLevelDouble }, { map.projection.toPixels(it, null) },
    )

    private var event: Event? = null
    private var topInset = 0f
    private var bottomInset = 0f
    var onOpen: ((Event) -> Unit)? = null

    var onDismiss: (() -> Unit)? = null

    init {
        callout.findViewById<View>(R.id.calloutCover).clipToOutline = true
        callout.findViewById<View>(R.id.calloutClose).setOnClickListener { hide() }
        callout.visibility = View.GONE
        callout.setOnClickListener { event?.let { onOpen?.invoke(it) } }
    }

    fun show(value: Event) {
        event = value
        callout.findViewById<TextView>(R.id.calloutTitle).text = value.title
        callout.findViewById<TextView>(R.id.calloutTime).text = eventDateTime(value)
        callout.findViewById<TextView>(R.id.calloutPrice).apply {
            visibility = if (value.isFree || value.price != null) View.VISIBLE else View.GONE
            text = if (value.price == 0.0) "Бесплатно" else eventPriceDetails(value)
        }
        callout.findViewById<ImageView>(R.id.calloutCategory).setImageResource(categoryIcons.getValue(categoryOf(value)))
        callout.findViewById<ImageView>(R.id.calloutPhoto).load(posterUrl(value.photoUrl, thumbnail = true)) {
            crossfade(true)
        }
        callout.visibility = View.VISIBLE
        callout.bringToFront()
        callout.doOnLayout { reposition() }
    }

    fun hide() {
        if (event == null) return
        event = null
        callout.visibility = View.GONE
        onDismiss?.invoke()
    }

    fun selectedEventId(): String? = event?.id

    fun setReservedInsets(top: Float, bottom: Float) {
        topInset = top
        bottomInset = bottom
    }

    fun reposition() {
        val current = event ?: return
        val availableWidth = (mapView.width - 16 * density).toInt().coerceAtLeast(1)
        if (callout.layoutParams.width > availableWidth) {
            callout.layoutParams = callout.layoutParams.apply { width = availableWidth }
            callout.requestLayout()
        }
        val point = project(GeoPoint(current.lat, current.lng))
        val markerRadius = MarkerSizes.base(zoom()) * density / 2
        val horizontal = point.x - callout.width / 2f
        val maxX = (mapView.width - callout.width - 8 * density).coerceAtLeast(8 * density)
        callout.translationX = horizontal.coerceIn(8 * density, maxX)
        val top = topInset + 8 * density
        val bottom = (mapView.height - bottomInset - callout.height - 8 * density).coerceAtLeast(top)
        val above = point.y - callout.height - 2 * markerRadius - 14 * density
        val below = point.y + 8 * density
        callout.translationY = when {
            above in top..bottom -> above
            below in top..bottom -> below
            else -> above.coerceIn(top, bottom)
        }
    }
}
