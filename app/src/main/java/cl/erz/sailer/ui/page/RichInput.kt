package cl.erz.sailer.ui.page

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import androidx.core.text.HtmlCompat

/** The site's rich texts, edited in a plain EditText: line breaks, links, bold and italics survive. */
object RichInput {

    private val TAG = Regex("<\\s*/?\\s*([a-zA-Z0-9]+)([^>]*)>")
    private val EDITABLE = setOf("p", "br", "a", "b", "strong", "i", "em", "u", "span", "div")

    /** Whether nothing of [html] would be lost: images, lists and formulas are left to the site's editor. */
    fun canEdit(html: String): Boolean = TAG.findAll(html).all { it.groupValues[1].lowercase() in EDITABLE && "style=" !in it.groupValues[2] }

    fun fromHtml(html: String): CharSequence =
        if (html.isBlank()) "" else HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).trimEnd()

    fun toHtml(text: CharSequence): String {
        val spanned = text as? Spanned
        val result = StringBuilder()
        var at = 0
        while (at < text.length) {
            val next = spanned?.nextSpanTransition(at, text.length, Any::class.java) ?: text.length
            val spans = spanned?.getSpans(at, next, Any::class.java).orEmpty().filter { spanned!!.getSpanStart(it) <= at && spanned.getSpanEnd(it) >= next }
            val link = spans.filterIsInstance<URLSpan>().firstOrNull()?.url
            val style = spans.filterIsInstance<StyleSpan>().fold(0) { all, span -> all or span.style }
            // While typing, the keyboard underlines the current word; that's not the text's.
            val isUnderlined = spans.any { it is UnderlineSpan && spanned!!.getSpanFlags(it) and Spanned.SPAN_COMPOSING == 0 }
            val tags = listOfNotNull(
                link?.let { "a href=\"${escape(it)}\"" },
                "b".takeIf { style and Typeface.BOLD != 0 }, "i".takeIf { style and Typeface.ITALIC != 0 }, "u".takeIf { isUnderlined },
            )
            tags.forEach { result.append("<$it>") }
            result.append(escape(text.subSequence(at, next).toString()).replace("\n", "<br>"))
            tags.reversed().forEach { result.append("</${it.substringBefore(' ')}>") }
            at = next
        }
        return result.toString()
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
