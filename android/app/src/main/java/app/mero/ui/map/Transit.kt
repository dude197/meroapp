package app.mero.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Typeface
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point as GeoPointJson
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

private val colors = mapOf("M" to "#F45760", "D1" to "#F4AD35", "D2" to "#F461A4",
    "D3" to "#FF823C", "D4" to "#46CE99")
private data class Station(val line: String, val point: GeoPoint, val name: String)
private var cached: List<Station>? = null

@Synchronized
private fun stations(context: Context): List<Station> = cached ?: context.assets
    .open("moscow-stations.tsv").bufferedReader().useLines { rows ->
        rows.map {
            val (line, lat, lng, name) = it.split('\t')
            Station(line, GeoPoint(lat.toDouble(), lng.toDouble()), name)
        }.toList().also { cached = it }
    }

private fun badge(line: String, density: Float): Bitmap {
    val metro = line == "M"
    val w = if (metro) 17f else 23f
    val bmp = Bitmap.createBitmap(kotlin.math.ceil(w * density).toInt(),
        kotlin.math.ceil(17 * density).toInt(), Bitmap.Config.ARGB_8888)
    bmp.density = (160 * density).toInt()
    val canvas = Canvas(bmp)
    canvas.scale(density, density)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val radius = if (metro) 8.5f else 5f
    paint.color = Color.rgb(19, 21, 28)
    canvas.drawRoundRect(0f, 0f, w, 17f, radius, radius, paint)
    paint.color = Color.parseColor(colors.getValue(line))
    canvas.drawRoundRect(1f, 1f, w - 1f, 16f, radius - 1, radius - 1, paint)
    paint.color = if (metro) Color.WHITE else Color.rgb(19, 21, 28)
    paint.textAlign = Paint.Align.CENTER
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textSize = if (metro) 11f else 10f
    canvas.drawText(line, w / 2, 8.5f - (paint.ascent() + paint.descent()) / 2, paint)
    return bmp
}

internal fun Style.addTransit(context: Context) {
    colors.keys.forEach { addImage("station-$it", badge(it, context.resources.displayMetrics.density)) }
    val points = stations(context).map { station ->
        Feature.fromGeometry(GeoPointJson.fromLngLat(station.point.longitude, station.point.latitude)).apply {
            addStringProperty("badge", "station-${station.line}")
            addStringProperty("name", station.name)
        }
    }
    addSource(GeoJsonSource("stations", FeatureCollection.fromFeatures(points)))
    addLayer(SymbolLayer("transit", "stations").apply {
        minZoom = 10.5f
        setProperties(
            iconImage(get("badge")), iconPadding(4f),
            textField(step(zoom(), literal(""), stop(13, get("name")))),
            textOptional(true), textFont(arrayOf("Noto Sans Regular")), textSize(11f),
            textAnchor("top"), textOffset(arrayOf(0f, 1f)), textMaxWidth(11f),
            textColor("#D4DBEB"), textHaloColor("#11141A"), textHaloWidth(1.6f)
        )
    })
}

// Alternative raster map. Draw underneath events and leave all gestures to the map.
internal class TransitOverlay(context: Context) : Overlay() {
    private val stops = stations(context)
    private val scale = context.resources.displayMetrics.density
    private val icons = colors.keys.associateWith { badge(it, scale) }
    private val pixel = Point()
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * scale
        color = Color.WHITE
        setShadowLayer(3 * scale, 0f, 0f, Color.BLACK)
    }
    override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
        if (shadow || map.zoomLevelDouble < 13.0) return
        val projection = map.projection
        val bounds = map.boundingBox
        for (station in stops) {
            if (!bounds.contains(station.point)) continue
            projection.toPixels(station.point, pixel)
            val icon = icons.getValue(station.line)
            canvas.drawBitmap(icon, pixel.x - icon.width / 2f, pixel.y - icon.height / 2f, null)
            if (map.zoomLevelDouble >= 16) {
                canvas.drawText(station.name, pixel.x.toFloat(), pixel.y + 21 * scale, label)
            }
        }
    }
}
