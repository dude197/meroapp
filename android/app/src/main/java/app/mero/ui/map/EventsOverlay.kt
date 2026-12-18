package app.mero.ui.map

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import app.mero.ui.categoryIcons
import app.mero.ui.categoryOf
import app.mero.model.Event
import app.mero.ui.eventCategoryColor
import app.mero.ui.theme.MeroColors
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

class EventsOverlay(private val context: Context) : Overlay() {
    var onEventTap: ((Event) -> Unit)? = null
    var onEventOpen: ((Event) -> Unit)? = null
    var onMultiTap: ((List<Event>) -> Unit)? = null
    var onClusterZoom: ((GeoPoint) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null

    private val density = context.resources.displayMetrics.density
    private var events = emptyList<Event>()
    private var places = emptyList<List<Event>>()
    private var lastWorld = Double.NaN
    private var topInset = 0
    private var bottomInset = 0
    private var orderedItems: List<DisplayItem> = emptyList()
    private var liveIds: Set<String> = emptySet()
    private var zoom = 14.2
    private var selectedId: String? = null
    private var userPoint: GeoPoint? = null
    private var locationFallback = true
    private var map: MapView? = null
    private var paused = false
    private var interacting = false
    private var pulsePhase = 0f
    private var userPhase = 0f
    private var lastFrameAt = 0L
    private val iconCache = mutableMapOf<Int, Drawable?>()
    private val pointer = Path()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() }

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastFrameAt < 33L) return@addUpdateListener
            lastFrameAt = now
            pulsePhase = (now % 1800L) / 1800f
            userPhase = (now % 2200L) / 2200f
            map?.postInvalidate()
        }
    }

    private data class HitBox(val item: DisplayItem, val x: Float, val y: Float, val radius: Float)
    private val hitBoxes = mutableListOf<HitBox>()
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun attach(mapView: MapView) {
        map = mapView
        mapView.overlays.add(this)
        updateAnimationState()
    }

    fun detach() {
        animator.cancel()
        map?.overlays?.remove(this)
        map = null
        iconCache.clear()
    }

    fun updateEvents(value: List<Event>, top: Int, bottom: Int) {
        if (topInset != top || bottomInset != bottom) {
            topInset = top
            bottomInset = bottom
            map?.postInvalidate()
        }
        if (events == value) return
        events = value
        liveIds = events.filter { it.isLive }.mapTo(mutableSetOf()) { it.id }
        rebuildPlaces()
    }

    private fun rebuildPlaces() {
        places = EventClusterer.places(events, selectedId)
        lastWorld = Double.NaN
        map?.postInvalidate()
    }

    fun select(eventId: String?) {
        if (eventId == selectedId) return
        selectedId = eventId
        rebuildPlaces()
    }

    fun setUserLocation(point: GeoPoint, fallback: Boolean) {
        userPoint = point
        locationFallback = fallback
        updateAnimationState()
    }

    fun setPaused(value: Boolean) {
        paused = value
        updateAnimationState()
    }

    fun setInteracting(value: Boolean) {
        interacting = value
        updateAnimationState()
    }

    private fun updateAnimationState() {
        val eventAnimations = zoom >= 11 && orderedItems.any {
            it is DisplayItem.Single && (it.event.isHot || it.event.id in liveIds)
        }
        val userAnimation = userPoint != null && !locationFallback
        val shouldRun = map != null && !paused && !interacting && (eventAnimations || userAnimation)
        if (shouldRun) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val projection = mapView.projection
        render(canvas, mapView.width, mapView.height, mapView.zoomLevelDouble, projection.worldMapSize / density) {
            projection.toPixels(it, null)
        }
    }

    internal fun items(currentZoom: Double, world: Double): List<DisplayItem> {
        // Tile source changes can change the projection even at the same zoom level.
        if (lastWorld != world || zoom != currentZoom) {
            zoom = currentZoom
            lastWorld = world
            val selectedEvent = events.firstOrNull { it.id == selectedId }
            orderedItems = sortItems(EventClusterer.arrange(places, zoom, selectedEvent, world))
            updateAnimationState()
        }
        return orderedItems
    }

    internal fun spriteKey(item: DisplayItem): String {
        val size = MarkerSizes.base(zoom)
        if (item is DisplayItem.Single) {
            val e = item.event
            return "pin-$size-${categoryOf(e)}-${e.isHot}-${e.id in liveIds}-${e.id == selectedId}"
        }
        val group = if (item is DisplayItem.Multi) item.events else (item as DisplayItem.Cluster).events
        return "count-$size-${group.size}-${group.any { it.id in liveIds }}"
    }

    internal fun sprite(item: DisplayItem): Bitmap {
        val r = MarkerSizes.base(zoom) * density / 2f
        val w = kotlin.math.ceil(r + 8 * density).toInt()
        val h = kotlin.math.ceil(2 * r + 16 * density).toInt()
        val bitmap = Bitmap.createBitmap(context.resources.displayMetrics, w * 2, h, Bitmap.Config.ARGB_8888)
        drawItem(Canvas(bitmap), item, w.toFloat(), h - r - 10 * density, r)
        return bitmap
    }

    private fun drawItem(canvas: Canvas, item: DisplayItem, x: Float, y: Float, radius: Float) {
        when (item) {
            is DisplayItem.Single -> drawPin(canvas, x, y, radius, item.event, item.event.id == selectedId)
            is DisplayItem.Cluster -> drawCount(canvas, x, y, radius, item.events)
            is DisplayItem.Multi -> drawCount(canvas, x, y, radius, item.events)
        }
    }

    private fun render(canvas: Canvas, width: Int, height: Int, currentZoom: Double, world: Double,
                       project: (GeoPoint) -> android.graphics.Point) {
        items(currentZoom, world)
        val radius = MarkerSizes.base(zoom) * density / 2f
        val lift = radius + 6f * density
        hitBoxes.clear()
        if (!locationFallback) userPoint?.let {
            val point = project(it)
            drawUser(canvas, point.x.toFloat(), point.y.toFloat())
        }
        val selected = selectedId?.let { id ->
            orderedItems.filterIsInstance<DisplayItem.Single>().firstOrNull { it.event.id == id }
                ?.let { project(it.center()) }
        }
        for (item in orderedItems) {
            val point = project(item.center())
            val x = point.x.toFloat()
            val y = point.y - lift
            val chosen = item is DisplayItem.Single && item.event.id == selectedId
            if (selected != null && !chosen &&
                Math.hypot((point.x - selected.x).toDouble(), (point.y - selected.y).toDouble()) < radius * 2 + 10 * density) continue
            if (x < radius || x > width - radius || y - radius < topInset || y + lift > height - bottomInset) continue
            drawItem(canvas, item, x, y, radius)
            hitBoxes += HitBox(item, x, y, maxOf(24f * density, lift))
        }
    }

    private fun pinBase(canvas: Canvas, x: Float, y: Float, r: Float, fill: Int, edge: Int) {
        val tip = y + r + 6 * density
        canvas.drawOval(x - 5 * density, tip - 2 * density, x + 5 * density, tip + 2 * density, shadowPaint)
        canvas.drawCircle(x, y + 2 * density, r + 2 * density, shadowPaint)
        pointer.rewind()
        pointer.moveTo(x - 7 * density, y + r - 2 * density)
        pointer.lineTo(x, tip)
        pointer.lineTo(x + 7 * density, y + r - 2 * density)
        pointer.close()
        circlePaint.color = edge
        canvas.drawPath(pointer, circlePaint)
        circlePaint.color = fill
        canvas.drawCircle(x, y, r, circlePaint)
        borderPaint.color = edge
        borderPaint.strokeWidth = 1.6f * density
        canvas.drawCircle(x, y, r, borderPaint)
    }

    private fun drawPin(canvas: Canvas, x: Float, y: Float, r: Float, event: Event, chosen: Boolean) {
        val live = event.id in liveIds
        val accent = when {
            live -> meroColor(MeroColors.Success)
            event.isHot -> Color.rgb(255, 158, 95)
            else -> meroColor(eventCategoryColor(event))
        }
        if (chosen || live || event.isHot) {
            ringPaint.color = withAlpha(accent, if (chosen) 0.8f else (1 - pulsePhase) * 0.52f)
            ringPaint.strokeWidth = 2 * density
            canvas.drawCircle(x, y, r + density * (if (chosen) 4f else 2f + pulsePhase * 5), ringPaint)
        }
        pinBase(canvas, x, y, r, accent, if (chosen) Color.WHITE else blendColors(accent, Color.WHITE, 0.38f))
        val resource = categoryIcons.getValue(categoryOf(event))
        val icon = iconCache.getOrPut(resource) {
            ContextCompat.getDrawable(context, resource)?.mutate()?.apply { setTint(meroColor(MeroColors.OnEvent)) }
        }
        val half = r * 0.55f
        icon?.setBounds((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
        icon?.draw(canvas)
    }

    private fun drawCount(canvas: Canvas, x: Float, y: Float, r: Float, events: List<Event>) {
        val accent = meroColor(MeroColors.Event)
        val large = events.size >= 10
        val fill = if (large) accent else Color.rgb(35, 29, 24)
        val color = if (large) meroColor(MeroColors.OnEvent) else accent
        val size = r + (if (large) 2f else 0f) * density
        pinBase(canvas, x, y, size, fill, if (large) Color.rgb(255, 215, 144) else accent)
        textPaint.isFakeBoldText = true
        textPaint.textSize = size * (if (events.size >= 100) 0.68f else 0.84f)
        textPaint.color = color
        canvas.drawText(events.size.toString(), x, baseline(y), textPaint)
        if (events.any { it.id in liveIds }) {
            circlePaint.color = meroColor(MeroColors.Success)
            canvas.drawCircle(x + size * 0.72f, y - size * 0.72f, 4f * density, circlePaint)
            borderPaint.color = Color.rgb(24, 24, 24)
            canvas.drawCircle(x + size * 0.72f, y - size * 0.72f, 4f * density, borderPaint)
        }
    }

    private fun drawUser(canvas: Canvas, x: Float, y: Float) {
        val ringColor = meroColor(MeroColors.Navigation)
        if (!locationFallback) {
            repeat(2) { index ->
                val phase = (userPhase + index * 0.5f) % 1f
                ringPaint.color = withAlpha(ringColor, (1 - phase) * 0.45f)
                ringPaint.strokeWidth = 1.8f * density
                canvas.drawCircle(x, y, (8 + phase * 30) * density, ringPaint)
            }
        }
        circlePaint.color = Color.WHITE
        canvas.drawCircle(x, y, 8 * density, circlePaint)
        borderPaint.color = ringColor
        borderPaint.strokeWidth = 3 * density
        canvas.drawCircle(x, y, 8 * density, borderPaint)
    }

    override fun onSingleTapConfirmed(event: MotionEvent, mapView: MapView): Boolean {
        return tap(event.x, event.y)
    }

    private fun tap(x: Float, y: Float): Boolean {
        val hit = hitBoxes.minByOrNull {
            val dx = x - it.x
            val dy = y - it.y
            dx * dx + dy * dy
        }
        if (hit != null && Math.hypot((x - hit.x).toDouble(), (y - hit.y).toDouble()) <= hit.radius) {
            return activate(hit.item)
        }
        return activate(null)
    }

    internal fun activate(item: DisplayItem?): Boolean {
        if (item != null) {
            when (item) {
                is DisplayItem.Cluster -> onClusterZoom?.invoke(item.center())
                is DisplayItem.Multi -> onMultiTap?.invoke(item.events)
                is DisplayItem.Single -> {
                    if (selectedId == item.event.id) onEventOpen?.invoke(item.event)
                    else onEventTap?.invoke(item.event)
                }
            }
            map?.postInvalidate()
            return true
        }
        if (selectedId != null) {
            select(null)
            onEmptyTap?.invoke()
            map?.postInvalidate()
        }
        return false
    }

    private fun sortItems(value: List<DisplayItem>): List<DisplayItem> = value.sortedWith(
        compareBy<DisplayItem>(
            { it is DisplayItem.Single && it.event.id == selectedId },
            { it is DisplayItem.Single && it.event.isHot },
            { it is DisplayItem.Single && it.event.id in liveIds },
            { it is DisplayItem.Single },
        ),
    )

    private fun baseline(y: Float) = y - (textPaint.descent() + textPaint.ascent()) / 2
    private fun meroColor(color: androidx.compose.ui.graphics.Color): Int = Color.argb(
        (color.alpha * 255).toInt(),
        (color.red * 255).toInt(),
        (color.green * 255).toInt(),
        (color.blue * 255).toInt(),
    )
    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)
    private fun blendColors(start: Int, end: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(start) + (Color.red(end) - Color.red(start)) * t).toInt(),
            (Color.green(start) + (Color.green(end) - Color.green(start)) * t).toInt(),
            (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * t).toInt(),
        )
    }
}
