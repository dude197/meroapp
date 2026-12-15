package app.mero.ui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import app.mero.R
import app.mero.model.Event
import coil.load
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.infowindow.InfoWindow

internal class EventPreviewWindow(
    private val map: MapView,
    private val onOpenDetails: (Event) -> Unit,
) : InfoWindow(R.layout.map_event_preview, map) {
    override fun onOpen(item: Any?) {
        val event = (item as? Marker)?.relatedObject as? Event ?: return
        val density = map.resources.displayMetrics.density
        val width = if (map.width > 0) {
            (map.width - 32 * density).toInt().coerceAtMost((320 * density).toInt())
        } else {
            (260 * density).toInt()
        }
        view.layoutParams = ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        val photo = view.findViewById<ImageView>(R.id.eventPhoto)
        if (event.photoUrl.isNullOrBlank()) {
            photo.visibility = View.GONE
        } else {
            photo.visibility = View.VISIBLE
            photo.load(event.photoUrl) { crossfade(true) }
        }
        val flags = buildList {
            if (event.isHot) add("HOT")
            if (isLive(event)) add("LIVE")
        }
        view.findViewById<TextView>(R.id.eventFlags).apply {
            text = flags.joinToString(" · ")
            visibility = if (flags.isEmpty()) View.GONE else View.VISIBLE
        }
        view.findViewById<TextView>(R.id.eventTitle).text = event.title
        val price = when {
            event.isFree -> "0 ₽"
            event.price == null -> "цена не указана"
            else -> "${event.price.toInt()} ₽"
        }
        view.findViewById<TextView>(R.id.eventMeta).text = "${eventDateTime(event)} · $price"
        view.setOnClickListener {
            close()
            onOpenDetails(event)
        }
    }

    override fun onClose() = Unit
}
