package app.mero.ui.map

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import app.mero.R
import app.mero.model.Event
import app.mero.ui.eventCategoryColor
import app.mero.ui.theme.MeroColors
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.max
import kotlin.math.sqrt

class EventsOverlay(private val context: Context) : Overlay() {
    var onEventTap: ((Event) -> Unit)? = null
    var onEventOpen: ((Event) -> Unit)? = null
    var onMultiTap: ((List<Event>) -> Unit)? = null
    var onClusterZoom: ((GeoPoint) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null

    private val density = context.resources.displayMetrics.density
    private var items: List<DisplayItem> = emptyList()
    private var orderedItems: List<DisplayItem> = emptyList()
    private var liveIds: Set<String> = emptySet()
    private var zoom = 14.2
    private var selectedId: String? = null
    private var userPoint: GeoPoint? = null
    private var locationFallback = true
    private var map: MapView? = null
    private var paused = false
    private var interacting = false
    private var firePhase = 0f
    private var pulsePhase = 0f
    private var userPhase = 0f
    private var lastFrameAt = 0L
    private val iconCache = mutableMapOf<String, Drawable?>()

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastFrameAt < 33L) return@addUpdateListener
            lastFrameAt = now
            firePhase = it.animatedValue as Float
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

    fun updateItems(value: List<DisplayItem>, currentZoom: Double) {
        items = value
        liveIds = value.flatMap { item ->
            when (item) {
                is DisplayItem.Single -> listOf(item.event)
                is DisplayItem.Multi -> item.events
                is DisplayItem.Cluster -> item.events
            }
        }.filter { it.isLive }.mapTo(mutableSetOf()) { it.id }
        zoom = currentZoom
        if (selectedId != null && selectedId !in value.filterIsInstance<DisplayItem.Single>().map { it.event.id }) {
            selectedId = null
            onEmptyTap?.invoke()
        }
        orderedItems = sortItems(value)
        updateAnimationState()
    }

    fun select(eventId: String?) {
        selectedId = eventId
        orderedItems = sortItems(items)
        map?.postInvalidate()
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
        val eventAnimations = zoom >= 11 && items.any {
            it is DisplayItem.Single && (it.event.isHot || it.event.id in liveIds)
        }
        val userAnimation = userPoint != null && !locationFallback
        val shouldRun = !paused && !interacting && (eventAnimations || userAnimation)
        if (shouldRun) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val projection = mapView.projection
        val compact = zoom < 11
        hitBoxes.clear()
        for (item in orderedItems) {
            val point = projection.toPixels(item.center(), null)
            val margin = 120 * density
            if (point.x < -margin || point.x > mapView.width + margin || point.y < -margin || point.y > mapView.height + margin) continue
            val x = point.x.toFloat()
            val y = point.y.toFloat()
            when (item) {
                is DisplayItem.Cluster -> {
                    val size = MarkerSizes.base(zoom) * 1.25f * density
                    drawCluster(canvas, x, y, size, item.events)
                    hitBoxes += HitBox(item, x, y, max(size / 2, 24 * density))
                }
                is DisplayItem.Multi -> {
                    val size = (MarkerSizes.base(zoom) + 12) * density
                    drawMulti(canvas, x, y, size, item.events)
                    hitBoxes += HitBox(item, x, y, max(size / 2, 24 * density))
                }
                is DisplayItem.Single -> {
                    val size = MarkerSizes.of(item.event, zoom, item.event.id in liveIds) * density
                    drawSingle(canvas, x, y, size, item.event, item.event.id == selectedId, compact)
                    hitBoxes += HitBox(item, x, y, max(size / 2, 24 * density))
                }
            }
        }
        userPoint?.let {
            val point = projection.toPixels(it, null)
            drawUser(canvas, point.x.toFloat(), point.y.toFloat())
        }
    }

    private fun drawSingle(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        event: Event,
        selected: Boolean,
        compact: Boolean,
    ) {
        val radius = size / 2
        if (event.isHot && !compact) FireRenderer.draw(canvas, x, y, radius, firePhase)
        if (event.id in liveIds && !event.isHot && !compact) {
            ringPaint.color = withAlpha(meroColor(MeroColors.Success), (1 - pulsePhase) * 0.55f)
            ringPaint.strokeWidth = 2 * density
            canvas.drawCircle(x, y, radius * (0.55f + pulsePhase * 0.45f), ringPaint)
        }
        val circleRadius = when {
            event.isHot && !compact -> radius * 0.42f
            event.id in liveIds && !compact -> radius * 0.55f
            else -> radius
        }
        val base = meroColor(eventCategoryColor(event))
        val (start, end) = when {
            event.isHot -> meroColor(MeroColors.Event) to meroColor(MeroColors.Danger)
            event.id in liveIds -> meroColor(MeroColors.Success) to meroColor(MeroColors.Navigation)
            else -> base to blendColors(Color.BLACK, base, 0.65f)
        }
        circlePaint.shader = LinearGradient(
            x - circleRadius,
            y - circleRadius,
            x + circleRadius,
            y + circleRadius,
            start,
            end,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, circleRadius, circlePaint)
        circlePaint.shader = null
        borderPaint.color = if (selected) Color.WHITE else withAlpha(Color.WHITE, if (compact) 0.5f else 0.35f)
        borderPaint.strokeWidth = (if (selected) 2f else if (compact) 1f else 1.2f) * density
        canvas.drawCircle(x, y, circleRadius, borderPaint)
        drawIcon(canvas, event, x, y, circleRadius, compact, selected)
    }

    private fun drawCluster(canvas: Canvas, x: Float, y: Float, size: Float, events: List<Event>) {
        val radius = size / 2
        circlePaint.color = meroColor(MeroColors.Surface)
        canvas.drawCircle(x, y, radius, circlePaint)
        borderPaint.color = meroColor(MeroColors.Event)
        borderPaint.strokeWidth = 2 * density
        canvas.drawCircle(x, y, radius, borderPaint)
        textPaint.textSize = radius * 0.7f
        textPaint.color = meroColor(MeroColors.Event)
        textPaint.isFakeBoldText = true
        canvas.drawText(events.size.toString(), x, baseline(y), textPaint)
        textPaint.isFakeBoldText = false
        drawGroupStatus(canvas, x, y, radius, events)
    }

    private fun drawMulti(canvas: Canvas, x: Float, y: Float, size: Float, events: List<Event>) {
        val radius = size / 2
        borderPaint.color = withAlpha(meroColor(MeroColors.Navigation), 0.45f)
        borderPaint.strokeWidth = density
        canvas.drawCircle(x, y, radius, borderPaint)
        circlePaint.color = meroColor(MeroColors.Surface)
        canvas.drawCircle(x, y, radius * 0.84f, circlePaint)
        borderPaint.color = meroColor(MeroColors.Event)
        borderPaint.strokeWidth = 2 * density
        canvas.drawCircle(x, y, radius * 0.84f, borderPaint)
        textPaint.textSize = radius * 0.72f
        textPaint.color = meroColor(MeroColors.Text)
        textPaint.isFakeBoldText = true
        canvas.drawText(events.size.toString(), x, baseline(y), textPaint)
        textPaint.isFakeBoldText = false
        drawGroupStatus(canvas, x, y, radius, events)
    }

    private fun drawGroupStatus(canvas: Canvas, x: Float, y: Float, radius: Float, events: List<Event>) {
        val color = when {
            events.any { it.isHot && it.status == "active" } -> meroColor(MeroColors.Danger)
            events.any { it.id in liveIds } -> meroColor(MeroColors.Success)
            else -> return
        }
        val dotX = x + radius * 0.68f
        val dotY = y - radius * 0.68f
        circlePaint.color = meroColor(MeroColors.Surface)
        canvas.drawCircle(dotX, dotY, 6 * density, circlePaint)
        circlePaint.color = color
        canvas.drawCircle(dotX, dotY, 4 * density, circlePaint)
    }

    private fun drawUser(canvas: Canvas, x: Float, y: Float) {
        val ringColor = if (locationFallback) Color.GRAY else meroColor(MeroColors.Navigation)
        if (!locationFallback) {
            repeat(2) { index ->
                val phase = (userPhase + index * 0.5f) % 1f
                ringPaint.color = withAlpha(ringColor, (1 - phase) * 0.45f)
                ringPaint.strokeWidth = 1.8f * density
                canvas.drawCircle(x, y, (8 + phase * 30) * density, ringPaint)
            }
        }
        circlePaint.color = if (locationFallback) meroColor(MeroColors.SecondaryText) else Color.WHITE
        canvas.drawCircle(x, y, 8 * density, circlePaint)
        borderPaint.color = ringColor
        borderPaint.strokeWidth = 3 * density
        canvas.drawCircle(x, y, 8 * density, borderPaint)
    }

    private fun drawIcon(
        canvas: Canvas,
        event: Event,
        x: Float,
        y: Float,
        radius: Float,
        compact: Boolean,
        selected: Boolean,
    ) {
        val icon = iconCache.getOrPut(event.id) { loadIcon(event) }
        if (icon != null) {
            val half = radius * 0.45f
            icon.setBounds((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
            icon.draw(canvas)
        } else {
            textPaint.textSize = (if (compact) 10f else if (selected) 20f else 16f) * density
            textPaint.color = meroColor(MeroColors.OnEvent)
            canvas.drawText(event.emoji, x, baseline(y), textPaint)
        }
    }

    private fun loadIcon(event: Event): Drawable? {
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
                event.tag.contains("концерт", true) -> R.drawable.ic_concert
                event.tag.contains("выстав", true) -> R.drawable.ic_art
                event.tag.contains("лекц", true) -> R.drawable.ic_study
                event.tag.contains("спорт", true) -> R.drawable.ic_sport
                event.tag.contains("кино", true) -> R.drawable.ic_cinema
                else -> R.drawable.ic_event
            }
        }
        return ContextCompat.getDrawable(context, resource)?.mutate()?.apply { setTint(meroColor(MeroColors.OnEvent)) }
    }

    override fun onSingleTapConfirmed(event: MotionEvent, mapView: MapView): Boolean {
        for (hitBox in hitBoxes.asReversed()) {
            val dx = event.x - hitBox.x
            val dy = event.y - hitBox.y
            if (sqrt(dx * dx + dy * dy) <= hitBox.radius + 8 * density) {
                when (val item = hitBox.item) {
                    is DisplayItem.Cluster -> onClusterZoom?.invoke(item.center())
                    is DisplayItem.Multi -> onMultiTap?.invoke(item.events)
                    is DisplayItem.Single -> {
                        if (selectedId == item.event.id) onEventOpen?.invoke(item.event)
                        else {
                            selectedId = item.event.id
                            onEventTap?.invoke(item.event)
                        }
                    }
                }
                mapView.postInvalidate()
                return true
            }
        }
        if (selectedId != null) {
            selectedId = null
            onEmptyTap?.invoke()
            mapView.postInvalidate()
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
