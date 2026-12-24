package cl.erz.sailer.ui.page

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ImageSpan
import android.text.style.URLSpan
import android.view.View
import android.widget.TextView
import androidx.core.text.HtmlCompat
import cl.erz.sailer.site.SiteIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Shows the site's HTML in a TextView: links open in the app, images load in place. */
class RichText(
    private val scope: CoroutineScope,
    private val linkColor: Int,
    private val onLink: (String) -> Unit,
    private val onImage: (String) -> Unit,
) {

    fun set(view: TextView, html: String, interactive: Boolean = true) {
        view.tag = html
        val images = mutableListOf<Pair<String, Placeholder>>()
        val spanned = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT, { source ->
            Placeholder(view).also { if (source != null) images += source to it }
        }, null)
        val text = SpannableStringBuilder(spanned)
        while (text.isNotEmpty() && text.last().isWhitespace()) text.delete(text.length - 1, text.length)
        while (text.isNotEmpty() && text.first().isWhitespace()) text.delete(0, 1)
        for (span in text.getSpans(0, text.length, URLSpan::class.java)) replace(text, span) { onLink(span.url) }
        for (span in text.getSpans(0, text.length, ImageSpan::class.java)) {
            val source = span.source ?: continue
            val at = text.getSpanStart(span)
            if (text.getSpans(at, at + 1, ClickableSpan::class.java).isEmpty()) {
                text.setSpan(Link { onImage(source) }, at, text.getSpanEnd(span), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        view.text = text
        // Set even when not interactive: rows are reused, and a movement method takes their taps.
        view.movementMethod = if (interactive && text.getSpans(0, text.length, ClickableSpan::class.java).isNotEmpty()) LinkMovementMethod.getInstance() else null
        if (view.movementMethod == null) {
            view.isClickable = false
            view.isLongClickable = false
        }
        for ((source, placeholder) in images) scope.launch {
            val bitmap = SiteIcons.loadImage(view.context, source, MAX_IMAGE_PX) ?: return@launch
            if (view.tag != html) return@launch
            placeholder.show(bitmap)
            // Lay the text out again around the image's size.
            view.text = text
        }
    }

    private fun replace(text: SpannableStringBuilder, span: URLSpan, action: () -> Unit) {
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        text.removeSpan(span)
        text.setSpan(Link(action), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private inner class Link(private val action: () -> Unit) : ClickableSpan() {
        override fun onClick(widget: View) = action()
        override fun updateDrawState(paint: TextPaint) {
            paint.color = linkColor
        }
    }

    private class Placeholder(private val view: TextView) : Drawable() {
        private var image: BitmapDrawable? = null

        fun show(bitmap: Bitmap) {
            val available = (view.width - view.totalPaddingLeft - view.totalPaddingRight).takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels * 4 / 5
            // Images made for a desktop screen, at the size they'd have there.
            val width = minOf(available, (bitmap.width * view.resources.displayMetrics.density).toInt())
            val height = bitmap.height * width / bitmap.width
            image = BitmapDrawable(view.resources, bitmap).apply { setBounds(0, 0, width, height) }
            setBounds(0, 0, width, height)
        }

        override fun draw(canvas: Canvas) { image?.draw(canvas) }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private companion object {
        const val MAX_IMAGE_PX = 1600
    }
}
