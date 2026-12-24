package cl.erz.sailer.page

import java.net.URLEncoder
import java.nio.charset.Charset

/** The site's forms are ISO-8859-1. */
object SiteEncoding {
    val CHARSET = Charsets.ISO_8859_1

    private val CHARSET_NAME = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)

    /**
     * How to read an answer of [contentType]. Pages say they're ISO-8859-1 but,
     * as browsers take for granted, are Windows-1252: the same with dashes,
     * curly quotes and "€" added. Some of the answers to scripts are UTF-8.
     */
    fun charsetOf(contentType: String?): Charset {
        val name = CHARSET_NAME.find(contentType.orEmpty())?.groupValues?.get(1) ?: return Charsets.UTF_8
        return runCatching { charset(if (name.equals("iso-8859-1", ignoreCase = true)) "windows-1252" else name) }.getOrDefault(Charsets.UTF_8)
    }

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
