package cl.erz.sailer.ui.page

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import cl.erz.sailer.R
import cl.erz.sailer.page.Block
import cl.erz.sailer.page.Thread
import cl.erz.sailer.ui.theme.Palette

/**
 * Who answers whom in a conversation: a line goes down from each message's
 * picture and turns into the ones that reply to it. Replies to the
 * conversation itself are set apart by a divider instead.
 */
class ThreadLines(private val palette: Palette, private val adapter: PageAdapter) : RecyclerView.ItemDecoration() {

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = palette.withAlpha(palette.onSurfaceMuted, 0.45f)
    }
    private val divider = Paint().apply { color = palette.divider }
    private val path = Path()

    private var shown: List<Block> = emptyList()
    private var depths: List<Int> = emptyList()
    private var open: List<Set<Int>> = emptyList()

    override fun onDraw(canvas: Canvas, list: RecyclerView, state: RecyclerView.State) {
        if (shown !== adapter.blocks) {
            shown = adapter.blocks
            depths = shown.map { level(it) }
            open = Thread.openLevels(depths)
        }
        line.strokeWidth = list.dp(1) * 1.5f
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val at = list.getChildAdapterPosition(child)
            val depth = depths.getOrNull(at) ?: continue
            val top = child.top + child.translationY
            val bottom = child.bottom + child.translationY
            if (at > 0 && depth <= 1) canvas.drawRect(0f, top, list.width.toFloat(), top + list.dp(1), divider)
            val author = child.findViewById<View>(R.id.author) ?: continue
            val middle = top + author.top + author.height / 2f
            for (level in 2..depth) {
                val x = lineX(child, level)
                if (level == depth) {
                    val turn = child.dp(8).toFloat()
                    path.rewind()
                    path.moveTo(x, top)
                    path.lineTo(x, middle - turn)
                    path.quadTo(x, middle, x + turn, middle)
                    path.lineTo(start(child, depth) - child.dp(2).toFloat(), middle)
                    canvas.drawPath(path, line)
                }
                if (level in open[at]) canvas.drawLine(x, top, x, bottom, line)
            }
            // Down from this one's picture to its first reply.
            if (depth >= 1 && (depths.getOrNull(at + 1) ?: 0) > depth) {
                val x = lineX(child, depth + 1)
                canvas.drawLine(x, top + author.bottom, x, bottom, line)
            }
        }
    }

    companion object {
        private const val STEP_DP = 24
        /** Deeper ones stay here: they'd get too narrow. Whom they answer is written too. */
        private const val DEEPEST = 5
        const val PICTURE_DP = 28

        /** The level [block] is drawn at. */
        private fun level(block: Block) = minOf((block as? Block.Post)?.depth ?: 0, DEEPEST)

        /** Where a message [depth] levels down starts; the first replies, at the edge like the message they answer. */
        fun start(view: View, depth: Int): Int = view.dp(16 + STEP_DP * (minOf(depth, DEEPEST) - 1).coerceAtLeast(0))

        /** The line that joins the replies at [level], under the middle of the picture they hang from. */
        private fun lineX(view: View, level: Int): Float = start(view, level - 1) + view.dp(PICTURE_DP) / 2f

        private fun View.dp(value: Int) = Math.round(value * resources.displayMetrics.density)
    }
}
