package app.mero.ui.map

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import app.mero.R
import app.mero.model.Event
import app.mero.ui.eventDateTime
import coil.load
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

class CalloutController(
    private val mapView: MapView,
    private val callout: View,
    private val density: Float,
) {
    private var event: Event? = null
    private var topInset = 0f
    private var bottomInset = 0f
    var onOpen: ((Event) -> Unit)? = null

    init {
        callout.visibility = View.GONE
        callout.setOnClickListener { event?.let { onOpen?.invoke(it) } }
    }

    fun show(value: Event) {
        event = value
        callout.findViewById<TextView>(R.id.calloutTitle).text = value.title
        callout.findViewById<TextView>(R.id.calloutTime).text = eventDateTime(value)
        callout.findViewById<TextView>(R.id.calloutHot).visibility = if (value.isHot) View.VISIBLE else View.GONE
        callout.findViewById<TextView>(R.id.calloutPrice).text = when {
            value.isFree || value.price == 0.0 -> "Бесплатно"
            value.price == null -> "Цена не указана"
            else -> "${value.price.toInt()} ₽"
        }
        callout.findViewById<ImageView>(R.id.calloutPhoto).load(value.photoUrl) {
            placeholder(R.drawable.bg_gradient_placeholder)
            error(R.drawable.bg_gradient_placeholder)
            crossfade(true)
        }
        callout.visibility = View.VISIBLE
        callout.bringToFront()
        callout.post { reposition() }
    }

    fun hide() {
        event = null
        callout.visibility = View.GONE
    }

    fun selectedEventId(): String? = event?.id

    fun setReservedInsets(top: Float, bottom: Float) {
        topInset = top
        bottomInset = bottom
    }

    fun reposition() {
        val current = event ?: return
        if (mapView.zoomLevelDouble < 12) {
            hide()
            return
        }
        val availableWidth = (mapView.width - 16 * density).toInt().coerceAtLeast(1)
        if (callout.layoutParams.width > availableWidth) {
            callout.layoutParams = callout.layoutParams.apply { width = availableWidth }
            callout.requestLayout()
        }
        val point = mapView.projection.toPixels(GeoPoint(current.lat, current.lng), null)
        val markerRadius = MarkerSizes.of(current, mapView.zoomLevelDouble) * density / 2
        val horizontal = point.x - callout.width / 2f
        val maxX = (mapView.width - callout.width - 8 * density).coerceAtLeast(8 * density)
        callout.translationX = horizontal.coerceIn(8 * density, maxX)
        val top = topInset + 8 * density
        val bottom = (mapView.height - bottomInset - callout.height - 8 * density).coerceAtLeast(top)
        val above = point.y - callout.height - markerRadius - 2 * density
        val below = point.y + markerRadius + 8 * density
        callout.translationY = when {
            above in top..bottom -> above
            below in top..bottom -> below
            else -> above.coerceIn(top, bottom)
        }
    }
}
