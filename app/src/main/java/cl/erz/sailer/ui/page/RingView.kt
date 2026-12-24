package cl.erz.sailer.ui.page

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator

/** A ring split into parts of a whole, clockwise from the top. What each one is goes in a legend beside it. */
class RingView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    class Part(val amount: Float, val color: Int)

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = THICKNESS_DP * density
    }
    private val bounds = RectF()
    private var parts: List<Part> = emptyList()
    private var emptyColor = 0
    private var progress = 1f
    private var animator: ValueAnimator? = null

    /** [emptyColor] is the whole ring's while there's nothing to show. */
    fun show(parts: List<Part>, emptyColor: Int, animate: Boolean) {
        this.parts = parts.filter { it.amount > 0f }
        this.emptyColor = emptyColor
        animator?.cancel()
        progress = 1f
        if (animate) animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ANIMATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.end()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val inset = paint.strokeWidth / 2
        val size = minOf(width, height).toFloat()
        bounds.set((width - size) / 2 + inset, (height - size) / 2 + inset, (width + size) / 2 - inset, (height + size) / 2 - inset)
        val total = parts.sumOf { it.amount.toDouble() }.toFloat()
        if (total <= 0f) {
            paint.color = emptyColor
            canvas.drawArc(bounds, 0f, 360f, false, paint)
            return
        }
        // The background shows between two parts; a single one closes the ring.
        val gap = if (parts.size > 1) Math.toDegrees((GAP_DP * density / (bounds.width() / 2)).toDouble()).toFloat() else 0f
        var start = -90f
        for (part in parts) {
            val sweep = part.amount / total * 360f * progress
            paint.color = part.color
            canvas.drawArc(bounds, start + gap / 2, (sweep - gap).coerceAtLeast(0.5f), false, paint)
            start += sweep
        }
    }

    private companion object {
        const val THICKNESS_DP = 16
        const val GAP_DP = 2
        const val ANIMATION_MS = 700L
    }
}
