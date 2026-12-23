package app.mero.ui.map

import android.content.Context
import android.graphics.Point
import android.graphics.PointF
import android.view.LayoutInflater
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
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.tile.TileOperation
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point as GeoPointJson
import org.osmdroid.util.GeoPoint
import kotlin.math.pow
import kotlin.math.roundToInt

internal class VectorMapView(
    context: Context,
    private val owner: LifecycleOwner,
    center: GeoPoint,
    zoom: Double,
    onBasemapFailure: () -> Unit,
    onGesture: () -> Unit,
    private val onViewport: (MapArea) -> Unit,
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
    private var tileErrors = 0
    private var hasBasemap = false
    private val startupTimeout = Runnable {
        if (!disposed && resumed && !hasBasemap) onBasemapFailure()
    }
    private var inset = 0
    private val surface: MapView
    private val markers = EventsOverlay(context)
    private val callout: CalloutController
    private var style: Style? = null
    private var location: GeoPoint? = null
    private var displayed: List<DisplayItem>? = null
    private val sprites = mutableSetOf<String>()

    private fun GeoPoint.feature() = Feature.fromGeometry(GeoPointJson.fromLngLat(longitude, latitude))

    private fun installLayers(loaded: Style) {
        if (disposed) return
        style = loaded
        loaded.addTransit(context)
        reportArea()
        loaded.addSource(GeoJsonSource("position"))
        loaded.addLayer(CircleLayer("position", "position").withProperties(
            circleRadius(7f), circleColor("#FFFFFF"), circleStrokeWidth(3f), circleStrokeColor("#EFB44B"),
        ))
        loaded.addSource(GeoJsonSource("events"))
        loaded.addLayer(SymbolLayer("pins", "events").withProperties(
            iconImage(get("sprite")), iconAnchor("bottom"), iconOffset(arrayOf(0f, 4f)),
            iconAllowOverlap(true), iconIgnorePlacement(false),
        ))
        updatePosition()
        refreshPins()
    }

    private fun updatePosition() {
        style?.getSourceAs<GeoJsonSource>("position")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(location?.feature()))
        )
    }

    // MapLibre moves the geographic features with the basemap. Panning never rebuilds the source.
    private fun refreshPins() {
        val loaded = style ?: return
        val z = map?.cameraPosition?.zoom ?: return
        val world = 512.0 * 2.0.pow(z)
        val items = markers.items(z + offset, world)
        if (items === displayed) return
        displayed = items
        val selected = items.filterIsInstance<DisplayItem.Single>()
            .firstOrNull { it.event.id == callout.selectedEventId() }?.center()
        val features = items.mapIndexedNotNull { index, item ->
            val point = item.center()
            if (selected != null && item != items.last() &&
                EventClusterer.separation(point.latitude, point.longitude, selected.latitude, selected.longitude, world)
                    < MarkerSizes.base(z + offset) + 10) return@mapIndexedNotNull null
            val key = markers.spriteKey(item)
            if (sprites.add(key)) loaded.addImage(key, markers.sprite(item))
            point.feature().apply {
                addStringProperty("sprite", key)
                addNumberProperty("index", index)
            }
        }
        loaded.getSourceAs<GeoJsonSource>("events")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    init {
        MapLibre.getInstance(context.applicationContext)
        surface = MapView(context, MapLibreMapOptions.createFromAttributes(context)
            .textureMode(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false)
            .compassEnabled(false).logoEnabled(false))
        addView(surface)
        val bubble = LayoutInflater.from(context).inflate(R.layout.view_callout, this, false)
        addView(bubble)
        callout = CalloutController(surface, bubble, density, { (map?.cameraPosition?.zoom ?: 0.0) + offset }, ::project)
        callout.onOpen = onSelect
        markers.onEventTap = { markers.select(it.id); callout.show(it) }
        markers.onEventOpen = onSelect
        markers.onMultiTap = onGroup
        callout.onDismiss = {
            markers.select(null)
            refreshPins()
        }
        markers.onEmptyTap = { callout.hide() }
        markers.onClusterZoom = { point ->
            onGesture()
            map?.let { it.animateCamera(CameraUpdateFactory.newLatLngZoom(point.latLng(), (it.cameraPosition.zoom + 2).coerceAtMost(19.0 - offset))) }
        }
        // The style and local event pins can render even when the street tiles never arrive.
        surface.addOnTileActionListener { action, _, _, _, _, _, source ->
            if (source != "openmaptiles" || disposed) return@addOnTileActionListener
            when (action) {
                TileOperation.EndParse -> {
                    hasBasemap = true
                    removeCallbacks(startupTimeout)
                    tileErrors = 0
                }
                TileOperation.Error -> if (++tileErrors == 3) onBasemapFailure()
                else -> Unit
            }
        }
        surface.addOnDidFailLoadingMapListener { if (!disposed) onBasemapFailure() }
        surface.onCreate(null)
        surface.getMapAsync { controller ->
            if (disposed) return@getMapAsync
            map = controller
            controller.setMaxZoomPreference(19.0 - offset)
            controller.moveCamera(CameraUpdateFactory.newLatLngZoom(target.latLng(), zoom - offset))
            controller.setStyle("asset://mero-night.json") { installLayers(it) }
            positionAttribution()
            controller.addOnCameraMoveStartedListener { reason ->
                callout.hide()
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onGesture()
            }
            controller.addOnCameraMoveListener { callout.hide() }
            controller.addOnCameraIdleListener {
                reportArea()
                val camera = controller.cameraPosition
                camera.target?.let { onCamera(it.latitude, it.longitude, camera.zoom + offset) }
                refreshPins()
                callout.reposition()
            }
            controller.addOnMapClickListener {
                val p = controller.projection.toScreenLocation(it)
                val index = controller.queryRenderedFeatures(p, "pins").firstOrNull()?.getNumberProperty("index")?.toInt()
                val consumed = markers.activate(index?.let { displayed?.getOrNull(it) })
                refreshPins()
                consumed
            }
        }
        owner.lifecycle.addObserver(this)
    }

    private fun GeoPoint.latLng() = LatLng(latitude, longitude)

    private fun project(point: GeoPoint): Point {
        val p = map?.projection?.toScreenLocation(point.latLng()) ?: return Point()
        return Point(p.x.roundToInt(), p.y.roundToInt())
    }

    fun reportArea() {
        val projection = map?.projection ?: return
        if (width == 0 || height == 0) return
        val nw = projection.fromScreenLocation(PointF(0f, 0f))
        val se = projection.fromScreenLocation(PointF(width.toFloat(), height.toFloat()))
        onViewport(MapArea(nw.latitude, nw.longitude, se.latitude, se.longitude))
    }

    fun moveTo(point: GeoPoint) {
        target = point
        map?.animateCamera(CameraUpdateFactory.newLatLng(point.latLng()))
    }

    private fun positionAttribution() {
        val gap = (12 * density).roundToInt()
        map?.uiSettings?.setAttributionMargins(gap, 0, gap, inset + gap)
    }

    fun update(events: List<Event>, liveIds: Set<String>, top: Int, bottom: Int, location: GeoPoint, fallback: Boolean) {
        markers.updateEvents(events, liveIds, top, bottom)
        val position = location.takeUnless { fallback }
        if (this.location != position) {
            this.location = position
            updatePosition()
        }
        callout.selectedEventId()?.let { id ->
            if (events.none { it.id == id }) {
                callout.hide()
            }
        }
        refreshPins()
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
        if (!hasBasemap) postDelayed(startupTimeout, 9000L)
    }

    override fun onPause(owner: LifecycleOwner) {
        removeCallbacks(startupTimeout)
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
        removeCallbacks(startupTimeout)
        owner.lifecycle.removeObserver(this)
        if (resumed) onPause(owner)
        if (started) onStop(owner)
        markers.detach()
        callout.hide()
        style = null
        map = null
        surface.onDestroy()
    }
}
