package app.mero.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Point
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.mero.R
import app.mero.model.Event
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.osmdroid.util.GeoPoint
import kotlin.math.pow
import kotlin.math.roundToInt

internal class VectorMapView(
    context: Context,
    private val owner: LifecycleOwner,
    center: GeoPoint,
    zoom: Double,
    onGesture: () -> Unit,
    onCamera: (Double, Double, Double) -> Unit,
    onSelect: (Event) -> Unit,
    onGroup: (List<Event>) -> Unit,
) : FrameLayout(context), DefaultLifecycleObserver {
    private val density = resources.displayMetrics.density
    // Keep saved camera and marker sizes in the same zoom units as the raster map.
    private val offset = kotlin.math.log2(2.0 * density)
    private var target = center
    private var map: MapLibreMap? = null
    private var started = false
    private var resumed = false
    private var disposed = false
    private var inset = 0
    private val surface: MapView
    private val markers = EventsOverlay(context)
    private val callout: CalloutController
    private val pins = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            val z = map?.cameraPosition?.zoom ?: return
            markers.render(canvas, width, height, z + offset, 512.0 * 2.0.pow(z), ::project)
        }
    }

    init {
        MapLibre.getInstance(context.applicationContext)
        surface = MapView(context, MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true).rotateGesturesEnabled(false).tiltGesturesEnabled(false)
            .compassEnabled(false).logoEnabled(false))
        addView(surface)
        addView(pins)
        markers.attachCanvas(pins)
        val bubble = LayoutInflater.from(context).inflate(R.layout.view_callout, this, false)
        addView(bubble, LayoutParams((230 * density).roundToInt(), LayoutParams.WRAP_CONTENT))
        callout = CalloutController(surface, bubble, density, { (map?.cameraPosition?.zoom ?: 0.0) + offset }, ::project)
        callout.onOpen = onSelect
        markers.onEventTap = { markers.select(it.id); callout.show(it) }
        markers.onEventOpen = onSelect
        markers.onMultiTap = onGroup
        markers.onEmptyTap = { markers.select(null); callout.hide() }
        markers.onClusterZoom = { point ->
            onGesture()
            map?.let { it.animateCamera(CameraUpdateFactory.newLatLngZoom(point.latLng(), (it.cameraPosition.zoom + 2).coerceAtMost(19.0 - offset))) }
        }
        surface.onCreate(null)
        surface.getMapAsync { controller ->
            if (disposed) return@getMapAsync
            map = controller
            controller.setMaxZoomPreference(19.0 - offset)
            controller.moveCamera(CameraUpdateFactory.newLatLngZoom(target.latLng(), zoom - offset))
            controller.setStyle("asset://mero-night.json")
            positionAttribution()
            controller.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onGesture()
                markers.setInteracting(true)
            }
            controller.addOnCameraMoveListener {
                pins.invalidate()
                callout.reposition()
            }
            controller.addOnCameraIdleListener {
                val camera = controller.cameraPosition
                camera.target?.let { onCamera(it.latitude, it.longitude, camera.zoom + offset) }
                markers.setInteracting(false)
                pins.invalidate()
                callout.reposition()
            }
            controller.addOnMapClickListener {
                val p = controller.projection.toScreenLocation(it)
                markers.tap(p.x, p.y)
            }
            pins.invalidate()
        }
        owner.lifecycle.addObserver(this)
    }

    private fun GeoPoint.latLng() = LatLng(latitude, longitude)

    private fun project(point: GeoPoint): Point {
        val p = map?.projection?.toScreenLocation(point.latLng()) ?: return Point()
        return Point(p.x.roundToInt(), p.y.roundToInt())
    }

    fun moveTo(point: GeoPoint) {
        target = point
        map?.animateCamera(CameraUpdateFactory.newLatLng(point.latLng()))
    }

    private fun positionAttribution() {
        val gap = (12 * density).roundToInt()
        map?.uiSettings?.setAttributionMargins(gap, 0, gap, inset + gap)
    }

    fun update(events: List<Event>, top: Int, bottom: Int, location: GeoPoint, fallback: Boolean) {
        markers.updateEvents(events, top, bottom)
        markers.setUserLocation(location, fallback)
        callout.selectedEventId()?.let { id ->
            if (events.none { it.id == id }) {
                callout.hide()
                markers.select(null)
            }
        }
        callout.setReservedInsets(top.toFloat(), bottom.toFloat())
        callout.reposition()
        if (inset != bottom) {
            inset = bottom
            positionAttribution()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        surface.onStart()
        started = true
    }

    override fun onResume(owner: LifecycleOwner) {
        surface.onResume()
        resumed = true
        markers.setPaused(false)
    }

    override fun onPause(owner: LifecycleOwner) {
        markers.setPaused(true)
        surface.onPause()
        resumed = false
    }

    override fun onStop(owner: LifecycleOwner) {
        surface.onStop()
        started = false
    }

    override fun onDestroy(owner: LifecycleOwner) = dispose()

    fun dispose() {
        if (disposed) return
        disposed = true
        owner.lifecycle.removeObserver(this)
        if (resumed) onPause(owner)
        if (started) onStop(owner)
        markers.detach()
        callout.hide()
        map = null
        surface.onDestroy()
    }
}
