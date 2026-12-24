package cl.erz.sailer.ui.page

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import cl.erz.sailer.page.Chart
import cl.erz.sailer.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Draws a [Chart]: bars for its first series, or all of them as a web. */
class ChartView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12 * resources.displayMetrics.scaledDensity }
    private val path = Path()
    private var chart: Chart? = null
    private var colors: List<Int> = emptyList()
    private var gridColor = 0

    fun show(chart: Chart, colors: List<Int>, palette: Palette) {
        this.chart = chart
        this.colors = colors
        gridColor = palette.divider
        text.color = palette.onSurfaceMuted
        // Bars left out are the ones with nothing; the names of a web's corners say little on their own.
        contentDescription = chart.series.joinToString(". ") { series ->
            series.name + ": " + chart.names.zip(series.values).filter { it.second != 0f }.joinToString { (name, value) -> "$name ${plain(value)}" }
        }
        invalidate()
    }

    private fun plain(value: Float) = if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()

    override fun onDraw(canvas: Canvas) {
        val chart = chart ?: return
        if (chart.isRadar) drawWeb(canvas, chart) else drawBars(canvas, chart)
    }

    private fun drawBars(canvas: Canvas, chart: Chart) {
        val values = chart.series.firstOrNull()?.values.orEmpty()
        if (values.isEmpty()) return
        val max = values.max().coerceAtLeast(1f)
        val left = text.measureText(plain(max)) + 8 * density
        val top = text.textSize
        val bottom = height - text.textSize * 1.8f
        line.strokeWidth = density
        line.color = gridColor
        for (value in listOf(0f, max)) {
            val y = bottom - (bottom - top) * value / max
            canvas.drawLine(left, y, width.toFloat(), y, line)
            canvas.drawText(plain(value), 0f, y + text.textSize * 0.35f, text)
        }
        val slot = (width - left) / values.size
        // Never so wide that a few of them look like blocks.
        val bar = minOf(slot * 0.7f, 40 * density).coerceAtLeast(density)
        fill.color = colors.first()
        values.forEachIndexed { i, value ->
            if (value <= 0f) return@forEachIndexed
            val x = left + slot * (i + 0.5f)
            canvas.drawRect(x - bar / 2, bottom - (bottom - top) * value / max, x + bar / 2, bottom, fill)
        }
        val y = height - text.textSize * 0.4f
        val first = chart.names.first()
        canvas.drawText(first, left, y, text)
        val last = chart.names.last()
        if (chart.names.size > 1) canvas.drawText(last, width - text.measureText(last), y, text)
    }

    private fun drawWeb(canvas: Canvas, chart: Chart) {
        val corners = chart.names.size
        if (corners < 3) return
        val max = chart.max.takeIf { it > 0f } ?: chart.series.maxOf { it.values.maxOrNull() ?: 0f }.coerceAtLeast(1f)
        val x = width / 2f
        val y = height / 2f
        val radius = minOf(x, y) - text.textSize * 2
        fun trace(distance: (Int) -> Float) {
            path.reset()
            for (i in 0 until corners) {
                val angle = 2 * PI * i / corners - PI / 2
                val px = x + (cos(angle) * distance(i)).toFloat()
                val py = y + (sin(angle) * distance(i)).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
        }
        line.strokeWidth = density
        line.color = gridColor
        for (ring in 1..RINGS) {
            trace { radius * ring / RINGS }
            canvas.drawPath(path, line)
        }
        chart.names.forEachIndexed { i, name ->
            val angle = 2 * PI * i / corners - PI / 2
            canvas.drawLine(x, y, x + (cos(angle) * radius).toFloat(), y + (sin(angle) * radius).toFloat(), line)
            val far = radius + text.textSize
            canvas.drawText(name, x + (cos(angle) * far).toFloat() - text.measureText(name) / 2, y + (sin(angle) * far).toFloat() + text.textSize * 0.35f, text)
        }
        chart.series.forEachIndexed { s, series ->
            trace { radius * (series.values.getOrElse(it) { 0f } / max).coerceIn(0f, 1f) }
            fill.color = colors[s]
            fill.alpha = 40
            canvas.drawPath(path, fill)
            // Thinner on top, so that equal ones still show.
            line.strokeWidth = (2 * (chart.series.size - s)) * density
            line.color = colors[s]
            canvas.drawPath(path, line)
        }
    }

    private companion object {
        const val RINGS = 4
    }
}
