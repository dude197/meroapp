package app.mero.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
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

private const val BADGE_ZOOM = 14f
private const val NAME_ZOOM = 15f
private val colors = mapOf("M" to "#FF5964", "D1" to "#FFC058", "D2" to "#FF80B9",
    "D3" to "#FF965D", "D4" to "#55D9AF")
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
    val w = if (metro) 26f else 34f
    val bmp = Bitmap.createBitmap(kotlin.math.ceil(w * density).toInt(),
        kotlin.math.ceil(26 * density).toInt(), Bitmap.Config.ARGB_8888)
    bmp.density = (160 * density).toInt()
    val canvas = Canvas(bmp)
    canvas.scale(density, density)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val accent = Color.parseColor(colors.getValue(line))
    val radius = if (metro) 11f else 7f
    val top = if (metro) 2f else 3f
    paint.color = Color.argb(160, 9, 12, 17)
    canvas.drawRoundRect(0f, top - 2, w, 28f - top, radius + 2, radius + 2, paint)
    paint.color = Color.rgb(24, 27, 35)
    canvas.drawRoundRect(2f, top, w - 2, 26f - top, radius, radius, paint)
    paint.color = accent
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.25f
    canvas.drawRoundRect(2f, top, w - 2, 26f - top, radius, radius, paint)
    paint.style = Paint.Style.FILL
    if (metro) {
        val symbol = Path().apply {
            moveTo(5f, 18f)
            lineTo(9.5f, 6.5f)
            lineTo(13f, 13f)
            lineTo(16.5f, 6.5f)
            lineTo(21f, 18f)
            lineTo(17.5f, 18f)
            lineTo(16f, 13.5f)
            lineTo(13f, 19f)
            lineTo(10f, 13.5f)
            lineTo(8.5f, 18f)
            close()
        }
        canvas.drawPath(symbol, paint)
    } else {
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 12f
        canvas.drawText(line, w / 2, 13f - (paint.ascent() + paint.descent()) / 2, paint)
    }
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
        minZoom = BADGE_ZOOM
        setProperties(
            iconImage(get("badge")), iconPadding(5f),
            iconOpacity(interpolate(linear(), zoom(), stop(BADGE_ZOOM, 0f), stop(BADGE_ZOOM + .4f, 1f))),
            textField(step(zoom(), literal(""), stop(NAME_ZOOM, get("name")))),
            textOptional(true), textFont(arrayOf("Noto Sans Regular")), textSize(12f),
            textAnchor("top"), textOffset(arrayOf(0f, 1.25f)), textMaxWidth(11f),
            textColor("#E2E6EF"), textHaloColor("#11141A"), textHaloWidth(1.8f)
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
        textSize = 12f * scale
        color = Color.rgb(226, 230, 239)
        setShadowLayer(3 * scale, 0f, 0f, Color.BLACK)
    }
    override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
        // osmdroid uses 256px tiles, MapLibre uses 512px at the same zoom.
        val zoom = map.zoomLevelDouble - 1
        if (shadow || zoom < BADGE_ZOOM) return
        val projection = map.projection
        val bounds = map.boundingBox
        val occupied = mutableListOf<RectF>()
        for (station in stops) {
            if (!bounds.contains(station.point)) continue
            projection.toPixels(station.point, pixel)
            val icon = icons.getValue(station.line)
            val x = pixel.x.toFloat()
            val y = pixel.y.toFloat()
            val area = RectF(x - icon.width / 2f, y - icon.height / 2f, x + icon.width / 2f, y + icon.height / 2f)
            area.inset(-3 * scale, -3 * scale)
            if (occupied.any { RectF.intersects(it, area) }) continue
            occupied.add(area)
            canvas.drawBitmap(icon, pixel.x - icon.width / 2f, pixel.y - icon.height / 2f, null)
            if (zoom >= NAME_ZOOM) {
                val half = label.measureText(station.name) / 2 + 3 * scale
                val caption = RectF(x - half, area.bottom, x + half, y + 32 * scale)
                if (occupied.any { RectF.intersects(it, caption) }) continue
                occupied.add(caption)
                canvas.drawText(station.name, x, y + 26 * scale, label)
            }
        }
    }
}
