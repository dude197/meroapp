package app.mero.ui.map

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.sin

object FireRenderer {
    private const val N = 14
    private const val PHI = 0.6180339887
    private val xSlots = FloatArray(N) { (((it * PHI) % 1.0) * 2.0 - 1.0).toFloat() }
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, cx: Float, cy: Float, radius: Float, phase: Float) {
        val glow = 0.32f + 0.10f * sin(phase * Math.PI * 4).toFloat()
        blurPaint.maskFilter = BlurMaskFilter(radius * 0.4f, BlurMaskFilter.Blur.NORMAL)
        blurPaint.color = withAlpha(0xFFFF6B2B.toInt(), glow)
        canvas.drawCircle(cx, cy - radius * 0.06f, radius * 0.58f, blurPaint)

        for (index in 0 until N) {
            val life = (phase + index / N.toFloat()) % 1f
            val bell = sin(life * Math.PI).toFloat()
            val opacity = bell * 0.92f
            if (opacity < 0.03f) continue
            val baseX = xSlots[index] * radius * 0.3f
            val wobble = sin(life * Math.PI * 2 + index * 2.4).toFloat() * radius * 0.14f +
                sin(life * Math.PI * 4.3 + index * 5.1).toFloat() * radius * 0.06f
            val x = cx + (baseX + wobble) * (1 - life * 0.6f)
            val y = cy - radius * 0.15f - life * radius * 0.65f
            val size = radius * (0.14f + bell * 0.1f)
            val color = if (life < 0.35f) {
                withAlpha(lerpColor(0xFFFFDD66.toInt(), 0xFFFF8C00.toInt(), life / 0.35f), opacity)
            } else {
                withAlpha(
                    lerpColor(0xFFFF8C00.toInt(), 0xFFE02000.toInt(), ((life - 0.35f) / 0.65f).coerceIn(0f, 1f)),
                    opacity * 0.85f,
                )
            }
            blurPaint.maskFilter = BlurMaskFilter(size * 1.4f, BlurMaskFilter.Blur.NORMAL)
            blurPaint.color = color
            canvas.drawCircle(x, y, size, blurPaint)
            corePaint.color = withAlpha(color, (opacity * 1.1f).coerceAtMost(1f))
            canvas.drawCircle(x, y, size * 0.3f, corePaint)
        }
        val coreGlow = 0.18f + 0.08f * sin(phase * Math.PI * 6).toFloat()
        blurPaint.maskFilter = BlurMaskFilter(radius * 0.18f, BlurMaskFilter.Blur.NORMAL)
        blurPaint.color = withAlpha(0xFFFFCC44.toInt(), coreGlow)
        canvas.drawCircle(cx, cy, radius * 0.26f, blurPaint)
        blurPaint.maskFilter = null
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)

    private fun lerpColor(start: Int, end: Int, fraction: Float): Int = Color.rgb(
        (Color.red(start) + (Color.red(end) - Color.red(start)) * fraction).toInt(),
        (Color.green(start) + (Color.green(end) - Color.green(start)) * fraction).toInt(),
        (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * fraction).toInt(),
    )
}
