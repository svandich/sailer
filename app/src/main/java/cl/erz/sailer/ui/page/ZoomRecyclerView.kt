package cl.erz.sailer.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.recyclerview.widget.RecyclerView

/**
 * A list that zooms as a whole, for a document's pages: pinch or double tap.
 * The list scrolls as usual underneath; the zoom moves a window over it.
 */
class ZoomRecyclerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : RecyclerView(context, attrs) {

    var zoom = 1f
        private set
    private var panX = 0f
    private var panY = 0f

    /** Called when a zoom ends, to draw what's on screen as sharp as it needs. */
    var onZoomed: () -> Unit = {}

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
        override fun onScaleEnd(detector: ScaleGestureDetector) = onZoomed()
    })

    private val drag = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            stopScroll()
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            panX -= dx
            val rows = Math.round(dy / zoom)
            // Past either end of the list, the window itself still has some way to go.
            if (canScrollVertically(if (dy > 0) 1 else -1)) scrollBy(0, rows) else panY -= dy
            settle()
            return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean = fling(0, (-vy / zoom).toInt())
        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoomTo(if (zoom > 1.2f) 1f else DOUBLE_TAP, e.x, e.y)
            onZoomed()
            return true
        }
    })

    private fun zoomTo(target: Float, x: Float, y: Float) {
        val next = target.coerceIn(1f, MAX)
        panX = x - (x - panX) * next / zoom
        panY = y - (y - panY) * next / zoom
        zoom = next
        settle()
    }

    private fun settle() {
        panX = panX.coerceIn(width * (1 - zoom), 0f)
        panY = panY.coerceIn(height * (1 - zoom), 0f)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        settle()
    }

    // The pages have nothing to tap: every touch is the document's.
    override fun onInterceptTouchEvent(e: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (!pinch.isInProgress) drag.onTouchEvent(e)
        return true
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(panX, panY)
        canvas.scale(zoom, zoom)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    private companion object {
        const val MAX = 5f
        const val DOUBLE_TAP = 2.5f
    }
}
