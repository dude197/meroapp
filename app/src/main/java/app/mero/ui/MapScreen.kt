package app.mero.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.mero.model.Event
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

@Composable
fun MapScreen(
    events: List<Event>,
    onSelect: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            Configuration.getInstance().userAgentValue = "Mero/1.0"
            MapView(context).apply {
                setTileSource(
                    XYTileSource(
                        "CartoDB Dark",
                        0,
                        19,
                        256,
                        ".png",
                        arrayOf("https://a.basemaps.cartocdn.com/dark_all/"),
                    ),
                )
                setMultiTouchControls(true)
                controller.setZoom(14.0)
                controller.setCenter(GeoPoint(55.7558, 37.6173))
            }
        },
        update = { map ->
            map.overlays.clear()
            events.forEach { event ->
                val marker = Marker(map)
                marker.position = GeoPoint(event.lat, event.lng)
                marker.title = event.title
                marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                marker.setOnMarkerClickListener { _, _ ->
                    onSelect(event)
                    true
                }
                map.overlays.add(marker)
            }
            map.invalidate()
        },
        onRelease = { it.onDetach() },
    )
}
