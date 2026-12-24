package cl.erz.sailer.ui.theme

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AnimationUtils
import android.view.animation.Interpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin

/**
 * The boat of the logo sailing on moving water, under a moon and stars, or a
 * sun in light themes. The background of WelcomeActivity and LoginActivity,
 * which move it from one [Scene] to the next.
 */
class SeaView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    /**
     * @param water height of the water, in dp from the bottom
     * @param boatX where the boat is: 0 is the left edge, 1 the right one
     * @param boatSize in dp
     * @param sky how far up the moon or sun is: 1 in the sky, 0 gone
     */
    data class Scene(val water: Float, val boatX: Float, val boatSize: Float, val sky: Float)

    var palette: Palette? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var scene = Scene(120f, 0.5f, 64f, 0f)
        set(value) {
            field = value
            invalidate()
        }

    /** How far the water has moved; another SeaView given the same one continues it. */
    var phase = 0f

    /** 1 is a calm sea. */
    var speed = 1f

    /** Called on every frame, with [phase]. */
    var onFrame: ((Float) -> Unit)? = null

    /** False when the user has turned animations off. */
    val moves = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val mainsail = PathParser.createPathFromPathData("M34,5C44,16 50,30 51,43H34Z")
    private val jib = PathParser.createPathFromPathData("M30,14C27,24 22,35 14,43H30Z")
    private val hull = PathParser.createPathFromPathData("M7,48H57C54,54 48,58 40,58H20C14,58 9,54 7,48Z")
    private var lastFrame = 0L
    private var surge = 0f
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Sails to [next], the water rushing by meanwhile. */
    fun sailTo(next: Scene, millis: Long, interpolator: Interpolator = AccelerateDecelerateInterpolator(), then: () -> Unit = {}) {
        animator?.cancel()
        surge = 0f
        if (!moves) {
            scene = next
            post(then)
            return
        }
        val from = scene
        fun mix(a: Float, b: Float, f: Float) = a + (b - a) * f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            addUpdateListener {
                val f = interpolator.getInterpolation(it.animatedFraction)
                surge = sin(PI * it.animatedFraction).toFloat()
                scene = Scene(mix(from.water, next.water, f), mix(from.boatX, next.boatX, f),
                    mix(from.boatSize, next.boatSize, f), mix(from.sky, next.sky, f))
            }
            addListener(object : AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: Animator) { canceled = true }
                override fun onAnimationEnd(animation: Animator) { if (!canceled) then() }
            })
            setInterpolator(null)
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        lastFrame = 0
        if (isVisible) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val p = palette ?: return
        if (moves) {
            val now = AnimationUtils.currentAnimationTimeMillis()
            if (lastFrame != 0L) phase += (now - lastFrame).coerceIn(0, 50) / 1000f * (speed + SURGE_SPEED * surge)
            lastFrame = now
            onFrame?.invoke(phase)
        }
        val night = ((0.6f - ColorUtils.calculateLuminance(p.background).toFloat()) / 0.6f).coerceIn(0f, 1f)
        val water = height - scene.water * density

        stars(canvas, p, night, water)
        moon(canvas, p, night)
        wave(canvas, water - 13 * density, 0, ColorUtils.blendARGB(p.background, p.sea, 0.28f))
        wave(canvas, water - 6 * density, 1, ColorUtils.blendARGB(p.background, p.sea, 0.48f))
        boat(canvas, p, night, water)
        wave(canvas, water, 2, waterColor(p))

        if (moves) postInvalidateOnAnimation()
    }

    private fun stars(canvas: Canvas, p: Palette, night: Float, water: Float) {
        if (night == 0f) return
        for (i in 0 until STARS) {
            // Scattered, but the same every time.
            val x = (i * 0.6180340f + 0.13f) % 1f * width
            val y = (i * 0.3819660f * 1.7f + 0.07f) % 1f * water * 0.92f
            val twinkle = 0.55f + 0.45f * sin(phase * 1.3f + i * 2.1f)
            paint.color = p.withAlpha(p.onSurface, night * twinkle * 0.5f)
            canvas.drawCircle(x, y, (0.7f + i % 3 * 0.45f) * density, paint)
        }
    }

    /** A sun in light themes; the shadow that slides over it makes it a crescent moon in dark ones. */
    private fun moon(canvas: Canvas, p: Palette, night: Float) {
        if (scene.sky <= 0f) return
        val r = 24 * density
        val x = width * 0.86f
        val y = -r * 1.5f + (r * 1.5f + 78 * density) * scene.sky
        val color = ColorUtils.blendARGB(p.accent, p.onSurface, night * 0.8f)
        val glow = r * (2.6f + 0.2f * sin(phase))
        paint.color = Color.BLACK
        paint.shader = RadialGradient(x, y, glow, p.withAlpha(color, 0.22f), p.withAlpha(color, 0f), Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, glow, paint)
        paint.shader = null
        path.rewind()
        path.addCircle(x, y, r, Path.Direction.CW)
        val shadow = Path().apply { addCircle(x - r * (2.1f - 1.6f * night), y - r * 0.25f * night, r, Path.Direction.CW) }
        path.op(shadow, Path.Op.DIFFERENCE)
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private fun boat(canvas: Canvas, p: Palette, night: Float, water: Float) {
        val size = scene.boatSize * density
        val x = scene.boatX * width
        if (x < -size || x > width + size) return
        val waterline = water - 3 * density
        val y = waterline + swell(x, 1)
        val slope = Math.toDegrees(atan((swell(x + size / 4, 1) - swell(x - size / 4, 1)) / (size / 2)).toDouble()).toFloat()
        val rushing = ((speed - 1) / 4).coerceIn(0f, 1f).coerceAtLeast(surge)

        // The wake, behind it.
        for (i in 0..2) {
            paint.color = p.withAlpha(p.onSurface, 0.35f * rushing * (1 - i * 0.25f))
            val start = x - size * (0.55f + i * 0.28f) + sin(phase * 5 + i) * 3 * density
            canvas.drawRoundRect(start - size * 0.2f, y - i * 4 * density, start, y - (i * 4 - 2) * density, density, density, paint)
        }

        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(slope + 3 * sin(phase * 1.7f) - 9 * rushing)
        canvas.scale(size / 64, size / 64)
        canvas.translate(-32f, -53f)
        paint.color = MAINSAIL
        canvas.drawPath(mainsail, paint)
        paint.color = ColorUtils.blendARGB(HULL_DARK, Color.WHITE, night)
        canvas.drawPath(jib, paint)
        paint.color = ColorUtils.blendARGB(HULL_LIGHT, HULL_DARK, night)
        canvas.drawPath(hull, paint)
        canvas.restore()
    }

    private fun wave(canvas: Canvas, top: Float, layer: Int, color: Int) {
        val step = 6 * density
        path.rewind()
        path.moveTo(0f, height.toFloat())
        var x = 0f
        while (x < width + step) {
            path.lineTo(x, top + swell(x, layer))
            x += step
        }
        path.lineTo(x, height.toFloat())
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }

    /** How much a wave is above or below its level at [x]. Those closer move faster. */
    private fun swell(x: Float, layer: Int): Float {
        val at = x / density
        val t = phase * (0.8f + 0.45f * layer)
        return density * (4.5f * sin(at / (34 - 4 * layer) + t + layer * 2) + 1.8f * cos(at / 15 + t * 1.6f + layer))
    }

    companion object {
        /** The water in front, also behind the system's navigation bar. */
        fun waterColor(p: Palette) = ColorUtils.blendARGB(p.background, p.sea, 0.7f)

        private const val SURGE_SPEED = 7f
        private const val STARS = 34

        // The logo's, whatever the theme (docs/DESIGN.md "Logo").
        private const val MAINSAIL = 0xFFE36F9A.toInt()
        private const val HULL_DARK = 0xFF369E80.toInt()
        private const val HULL_LIGHT = 0xFF288075.toInt()
    }
}
