package app.mero.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import app.mero.R
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import androidx.core.content.ContextCompat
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
    map: MapView,
    private val event: Event,
    private val selected: Boolean,
    private val animationProgress: () -> Float,
) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    private val live = isLive(event)
    private val hot = event.isHot
    private val zoom = map.zoomLevelDouble
    private val icon = eventIconDrawable(map, event)
    private val contentSizeDp = when {
        hot && zoom >= 15 -> 96
        hot && zoom >= 13 -> 78
        hot && zoom >= 11 -> 64
        live && !hot && zoom >= 15 -> 76
        live && !hot && zoom >= 13 -> 66
        live && !hot && zoom >= 11 -> 56
        zoom >= 15 -> 44
        zoom >= 13 -> 38
        zoom >= 11 -> 32
        zoom >= 9 -> 28
        else -> 22
    }
    private val hitSizeDp = maxOf(48, contentSizeDp)
    val animated: Boolean get() = hot || live
    private val progress: Float get() = animationProgress()

    override fun getIntrinsicWidth() = (hitSizeDp * density).toInt()
    override fun getIntrinsicHeight() = (hitSizeDp * density).toInt()

    override fun draw(canvas: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = contentSizeDp * density * when {
            hot -> 0.21f
            live && !hot -> 0.275f
            else -> 0.5f
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (live && !hot && zoom >= 11) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = withAlpha(meroColor(MeroColors.Success), 0.55f * (1 - progress))
            canvas.drawCircle(cx, cy, radius + progress * radius * 0.82f, paint)
            paint.style = Paint.Style.FILL
        }
        if (hot && zoom >= 11) drawHotParticles(canvas, cx, cy, radius, paint)
        val (start, end) = markerGradient(event, hot, live)
        paint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, start, end, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (selected) 2f else 1.2f) * density
        paint.color = if (selected) Color.WHITE else Color.argb(140, 241, 242, 242)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        drawEventIcon(canvas, icon, event.emoji, cx, cy, radius, paint)
    }

    private fun drawHotParticles(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        paint.color = withAlpha(meroColor(MeroColors.Event), 0.32f + 0.1f * sin(progress * PI.toFloat() * 4))
        paint.maskFilter = BlurMaskFilter(radius * 0.4f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawCircle(cx, cy - radius * 0.06f, radius * 0.58f, paint)
        for (index in 0 until 14) {
            val life = (progress + index / 14f) % 1f
            val bell = sin(life * PI.toFloat())
            val opacity = bell * 0.92f
            if (opacity < 0.03f) continue
            val baseX = fireXSlots[index] * radius * 0.3f
            val wobble = sin(life * PI.toFloat() * 2 + index * 2.4f) * radius * 0.14f +
                sin(life * PI.toFloat() * 4.3f + index * 5.1f) * radius * 0.06f
            val x = cx + (baseX + wobble) * (1 - life * 0.6f)
            val y = cy - radius * 0.15f - life * radius * 0.65f
            val size = radius * (0.14f + bell * 0.1f)
            val color = if (life < 0.35f) {
                blendColors(Color.rgb(255, 221, 102), meroColor(MeroColors.Event), life / 0.35f)
            } else {
                blendColors(meroColor(MeroColors.Event), meroColor(MeroColors.Danger), (life - 0.35f) / 0.65f)
            }
            paint.color = withAlpha(color, opacity)
            paint.maskFilter = BlurMaskFilter(size * 1.4f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawCircle(x, y, size, paint)
            paint.maskFilter = null
            paint.color = withAlpha(color, (opacity * 1.1f).coerceAtMost(1f))
            canvas.drawCircle(x, y, size * 0.3f, paint)
        }
        paint.maskFilter = null
    }

    companion object {
        private val fireXSlots = List(14) { index ->
            (((index * 0.6180339887) % 1.0) * 2.0 - 1.0).toFloat()
        }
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

internal class ClusterMarkerDrawable(private val map: MapView, private val events: List<Event>) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    private val dominantEvent = dominantEvent(events)
    private val icon = eventIconDrawable(map, dominantEvent)
    override fun getIntrinsicWidth() = (56 * density).toInt()
    override fun getIntrinsicHeight() = (56 * density).toInt()

    override fun draw(canvas: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = 20 * density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val (start, end) = markerGradient(dominantEvent, dominantEvent.isHot, isLive(dominantEvent))
        paint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, start, end, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        paint.color = Color.argb(180, 241, 242, 242)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        drawEventIcon(canvas, icon, dominantEvent.emoji, cx, cy, radius, paint)
        val badgeX = bounds.right - 10 * density
        val badgeY = bounds.top + 10 * density
        paint.color = meroColor(MeroColors.Text)
        canvas.drawCircle(badgeX, badgeY, 10 * density, paint)
        paint.color = meroColor(MeroColors.Background)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 11 * map.resources.displayMetrics.scaledDensity
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        canvas.drawText(events.size.toString(), badgeX, badgeY + 4 * density, paint)
    }
}

internal class MultiMarkerDrawable(map: MapView, private val events: List<Event>) : MapMarkerDrawable() {
    private val density = map.resources.displayMetrics.density
    private val icons = events.take(3).map { eventIconDrawable(map, it) }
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
            paint.textAlign = Paint.Align.CENTER
            drawEventIcon(canvas, icons[index], event.emoji, cx, cy, 17 * density, paint)
        }
        paint.color = meroColor(MeroColors.Text)
        canvas.drawCircle(bounds.right - 12 * density, bounds.bottom - 12 * density, 12 * density, paint)
        paint.color = meroColor(MeroColors.Background)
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

private fun eventIconDrawable(map: MapView, event: Event): Drawable? {
    val resource = when (event.emoji.lowercase()) {
        "party" -> R.drawable.ic_party
        "music", "mic" -> R.drawable.ic_concert
        "art", "theater" -> R.drawable.ic_art
        "food" -> R.drawable.ic_food
        "sport", "fitness" -> R.drawable.ic_sport
        "cinema" -> R.drawable.ic_cinema
        "games", "dice" -> R.drawable.ic_games
        "education" -> R.drawable.ic_study
        "network" -> R.drawable.ic_networking
        "nature" -> R.drawable.ic_nature
        "kids" -> R.drawable.ic_kids
        "hot", "star" -> R.drawable.ic_hot
        "event" -> R.drawable.ic_event
        else -> when {
            event.tag.contains("концерт", true) || event.tag.contains("музык", true) -> R.drawable.ic_concert
            event.tag.contains("выстав", true) || event.tag.contains("искус", true) -> R.drawable.ic_art
            event.tag.contains("лекц", true) || event.tag.contains("образ", true) -> R.drawable.ic_study
            event.tag.contains("спорт", true) -> R.drawable.ic_sport
            event.tag.contains("еда", true) -> R.drawable.ic_food
            event.tag.contains("кино", true) -> R.drawable.ic_cinema
            event.tag.contains("экскурс", true) || event.tag.contains("природ", true) -> R.drawable.ic_nature
            event.tag.contains("дет", true) -> R.drawable.ic_kids
            event.tag.contains("нетворк", true) -> R.drawable.ic_networking
            else -> R.drawable.ic_event
        }
    }
    return resource?.let {
        ContextCompat.getDrawable(map.context, it)?.mutate()?.apply { setTint(Color.WHITE) }
    }
}

private fun drawEventIcon(
    canvas: Canvas,
    icon: Drawable?,
    fallback: String,
    cx: Float,
    cy: Float,
    radius: Float,
    paint: Paint,
) {
    if (icon != null) {
        val half = radius * 0.45f
        icon.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
        icon.draw(canvas)
    } else {
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = radius * 0.85f
        paint.color = Color.WHITE
        canvas.drawText(fallback, cx, cy + radius * 0.3f, paint)
    }
}

private fun markerGradient(event: Event, hot: Boolean, live: Boolean): Pair<Int, Int> {
    val base = meroColor(eventCategoryColor(event))
    return when {
        hot -> meroColor(MeroColors.Event) to meroColor(MeroColors.Danger)
        live -> meroColor(MeroColors.Success) to meroColor(MeroColors.Navigation)
        else -> base to blendColors(Color.BLACK, base, 0.65f)
    }
}

private fun dominantEvent(events: List<Event>): Event {
    val counts = events.groupingBy { it.emoji }.eachCount()
    val max = counts.values.maxOrNull() ?: 1
    return events.firstOrNull { it.isHot && counts[it.emoji] == max }
        ?: events.first { counts[it.emoji] == max }
}

private fun meroColor(color: androidx.compose.ui.graphics.Color): Int =
    Color.argb((color.alpha * 255).toInt(), (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())

private fun withAlpha(color: Int, alpha: Float): Int =
    Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

private fun blendColors(start: Int, end: Int, fraction: Float): Int {
    val t = fraction.coerceIn(0f, 1f)
    return Color.rgb(
        (Color.red(start) + (Color.red(end) - Color.red(start)) * t).toInt(),
        (Color.green(start) + (Color.green(end) - Color.green(start)) * t).toInt(),
        (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * t).toInt(),
    )
}
