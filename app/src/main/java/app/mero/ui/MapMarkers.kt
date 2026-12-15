package app.mero.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import app.mero.model.Event
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal data class MarkerGroup(val center: GeoPoint, val events: List<Event>)

internal fun selectMapEvents(events: List<Event>): List<Event> {
    val sorted = events.sortedWith(
        compareByDescending<Event> { it.isHot }
            .thenByDescending { isLive(it) }
            .thenBy { runCatching { Instant.parse(it.startAt) }.getOrElse { Instant.MAX } },
    )
    val short = sorted.filterNot { isLongEvent(it) }.take(50)
    val long = sorted.filter { isLongEvent(it) }.take(10)
    return short + long
}

internal fun clusterEvents(events: List<Event>, zoom: Double): List<MarkerGroup> {
    val threshold = when {
        zoom >= 15.0 -> 80.0
        zoom >= 14.0 -> 330.0
        zoom >= 13.0 -> 1_000.0
        zoom >= 12.0 -> 2_000.0
        zoom >= 11.0 -> 5_000.0
        else -> 20_000.0
    }
    val groups = mutableListOf<MutableCluster>()
    events.forEach { event ->
        val target = groups.firstOrNull {
            distanceMeters(it.lat, it.lng, event.lat, event.lng) <= threshold
        }
        if (target == null) groups += MutableCluster(event) else target.add(event)
    }
    return groups.map { MarkerGroup(GeoPoint(it.lat, it.lng), it.events) }
}

internal fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val firstLat = Math.toRadians(lat1)
    val secondLat = Math.toRadians(lat2)
    val dLat = secondLat - firstLat
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) + cos(firstLat) * cos(secondLat) * sin(dLng / 2) * sin(dLng / 2)
    return 6_371_000 * 2 * atan2(sqrt(a), sqrt(1 - a))
}

internal fun isLive(event: Event, now: Instant = Instant.now()): Boolean {
    val start = runCatching { Instant.parse(event.startAt) }.getOrNull() ?: return false
    val end = event.endAt?.let { value -> runCatching { Instant.parse(value) }.getOrNull() } ?: start.plus(Duration.ofHours(3))
    return event.status == "active" && !now.isBefore(start) && now.isBefore(end)
}

private fun isLongEvent(event: Event): Boolean {
    if (!event.tag.contains("выстав", true)) return false
    val start = runCatching { Instant.parse(event.startAt) }.getOrNull() ?: return false
    val end = event.endAt?.let { value -> runCatching { Instant.parse(value) }.getOrNull() } ?: return false
    return Duration.between(start, end).toDays() >= 7
}

private class MutableCluster(event: Event) {
    val events = mutableListOf(event)
    private var latSum = event.lat
    private var lngSum = event.lng
    val lat: Double get() = latSum / events.size
    val lng: Double get() = lngSum / events.size

    fun add(event: Event) {
        events += event
        latSum += event.lat
        lngSum += event.lng
    }
}

internal abstract class MapMarkerDrawable : Drawable() {
    open fun stop() {}
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

internal class EventMarkerDrawable(
    private val map: MapView,
    private val event: Event,
    private val selected: Boolean,
    private val animationProgress: () -> Float,
) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    private val live = isLive(event)
    private val hot = event.isHot
    private val sizeDp = when {
        hot -> 58
        live -> 52
        else -> 48
    }
    val animated: Boolean get() = hot || live
    private val progress: Float get() = animationProgress()

    override fun getIntrinsicWidth() = (sizeDp * density).toInt()
    override fun getIntrinsicHeight() = (sizeDp * density).toInt()

    override fun draw(canvas: Canvas) {
        val center = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = sizeDp * density * 0.34f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (live) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = Color.argb((160 * (1 - progress)).toInt(), 143, 182, 232)
            canvas.drawCircle(center, cy, radius + progress * 10 * density, paint)
            paint.style = Paint.Style.FILL
        }
        if (hot) drawHotParticles(canvas, center, cy, radius, paint)
        val base = eventCategoryColor(event)
        val color = Color.rgb((base.red * 255).toInt(), (base.green * 255).toInt(), (base.blue * 255).toInt())
        paint.shader = RadialGradient(center - radius / 3, cy - radius / 3, radius * 1.6f, Color.WHITE, color, Shader.TileMode.CLAMP)
        canvas.drawCircle(center, cy, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (selected) 3f else 1.5f) * density
        paint.color = if (selected) Color.WHITE else Color.argb(190, 241, 242, 242)
        canvas.drawCircle(center, cy, radius, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = radius * 0.95f
        paint.color = Color.rgb(36, 26, 8)
        canvas.drawText(categoryEmoji(event), center, cy + radius * 0.34f, paint)
    }

    private fun drawHotParticles(canvas: Canvas, center: Float, cy: Float, radius: Float, paint: Paint) {
        paint.maskFilter = BlurMaskFilter(2.5f * density, BlurMaskFilter.Blur.NORMAL)
        for (index in 0 until 14) {
            val phase = (progress + index / 14f) % 1f
            val angle = index * 2 * PI / 14
            val distance = radius * (0.8f + phase * 0.55f)
            val x = center + cos(angle).toFloat() * distance
            val y = cy + sin(angle).toFloat() * distance - phase * 5 * density
            paint.color = Color.argb((220 * (1 - phase)).toInt(), 255, if (index % 2 == 0) 112 else 196, 54)
            canvas.drawCircle(x, y, (2.8f - phase * 1.6f) * density, paint)
        }
        paint.maskFilter = null
    }

}

internal fun createEventMarkerDrawable(
    map: MapView,
    event: Event,
    selected: Boolean,
    animationAllowed: Boolean = true,
    animationProgress: () -> Float,
): MapMarkerDrawable {
    val source = EventMarkerDrawable(map, event, selected, animationProgress)
    return if (source.animated && (selected || animationAllowed)) source else CachedMapMarkerDrawable(source)
}

private class CachedMapMarkerDrawable(private val source: MapMarkerDrawable) : MapMarkerDrawable() {
    private val bitmap = Bitmap.createBitmap(
        source.intrinsicWidth,
        source.intrinsicHeight,
        Bitmap.Config.ARGB_8888,
    ).also { bitmap ->
        source.setBounds(0, 0, bitmap.width, bitmap.height)
        source.draw(Canvas(bitmap))
    }

    override fun getIntrinsicWidth() = bitmap.width
    override fun getIntrinsicHeight() = bitmap.height

    override fun draw(canvas: Canvas) {
        canvas.drawBitmap(bitmap, null, bounds, null)
    }

    override fun stop() = source.stop()
}

internal class ClusterMarkerDrawable(map: MapView, private val count: Int) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    override fun getIntrinsicWidth() = (48 * density).toInt()
    override fun getIntrinsicHeight() = (48 * density).toInt()

    override fun draw(canvas: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = 20 * density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.rgb(31, 27, 31)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        paint.color = Color.rgb(233, 180, 87)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14 * density
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        canvas.drawText(count.toString(), cx, cy + 5 * density, paint)
    }
}

internal class MultiMarkerDrawable(map: MapView, private val events: List<Event>) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    override fun getIntrinsicWidth() = (58 * density).toInt()
    override fun getIntrinsicHeight() = (54 * density).toInt()

    override fun draw(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        events.take(3).forEachIndexed { index, event ->
            val cx = bounds.left + (22 + index * 8) * density
            val cy = bounds.top + (26 - index * 5) * density
            val base = eventCategoryColor(event)
            paint.color = Color.rgb((base.red * 255).toInt(), (base.green * 255).toInt(), (base.blue * 255).toInt())
            canvas.drawCircle(cx, cy, 17 * density, paint)
            paint.color = Color.rgb(36, 26, 8)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 16 * density
            canvas.drawText(categoryEmoji(event), cx, cy + 5 * density, paint)
        }
        paint.color = Color.rgb(31, 27, 31)
        canvas.drawCircle(bounds.right - 12 * density, bounds.bottom - 12 * density, 12 * density, paint)
        paint.color = Color.rgb(233, 180, 87)
        paint.textSize = 11 * density
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        canvas.drawText(events.size.toString(), bounds.right - 12 * density, bounds.bottom - 8 * density, paint)
    }
}

internal class UserLocationDrawable(map: MapView, private val available: Boolean) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    override fun getIntrinsicWidth() = (48 * density).toInt()
    override fun getIntrinsicHeight() = (48 * density).toInt()

    override fun draw(canvas: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = if (available) Color.rgb(143, 182, 232) else Color.rgb(149, 151, 154)
        canvas.drawCircle(cx, cy, 9 * density, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3 * density
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, 9 * density, paint)
    }
}

private fun categoryEmoji(event: Event): String = when {
    event.tag.contains("концерт", true) || event.tag.contains("музык", true) -> "♪"
    event.tag.contains("выстав", true) || event.tag.contains("искус", true) -> "◆"
    event.tag.contains("экскурс", true) || event.tag.contains("прогул", true) -> "↗"
    event.tag.contains("лекц", true) || event.tag.contains("образ", true) -> "A"
    event.tag.contains("спорт", true) -> "●"
    else -> "M"
}
