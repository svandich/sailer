package cl.erz.sailer.page

import java.net.URLEncoder

/** The site's forms are ISO-8859-1. */
object SiteEncoding {
    val CHARSET = Charsets.ISO_8859_1

    /** What ISO-8859-1 can't hold (emoji, "€") as HTML entities, which is what browsers send. */
    fun toSiteText(text: String): String {
        val encoder = CHARSET.newEncoder()
        if (encoder.canEncode(text)) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            if (code < 256) out.append(code.toChar()) else out.append("&#").append(code).append(';')
            i += Character.charCount(code)
        }
        return out.toString()
    }

    fun encode(text: String): String = URLEncoder.encode(toSiteText(text), "ISO-8859-1")
}
