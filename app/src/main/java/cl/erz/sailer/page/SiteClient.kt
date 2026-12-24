package cl.erz.sailer.page

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Requests to u-cursos.cl with the WebView's session: same cookies, same
 * User-Agent. Follows redirects itself, to know where a page ended up and so
 * that the cookies never leave the site.
 */
class SiteClient(private val context: Context) {

    class NotLoggedInException : IOException("not logged in")

    /** The site sent us elsewhere: [url] is for a browser. */
    class ExternalRedirectException(val url: String) : IOException("redirected outside the site")

    class Page(val url: String, val html: String)

    /** A file picked by the user, sent along with a form or uploaded on its own. */
    class Upload(val field: String, val name: String, val type: String, val open: () -> InputStream)

    suspend fun page(url: String, post: List<Pair<String, String>>? = null, multipart: Boolean = false): Page = withContext(Dispatchers.IO) {
        request(url, post, multipart, null) { connection, finalUrl -> Page(finalUrl, text(connection)) }
    }

    /** Runs one of the page's small actions (a star, a switch) and returns what it answers. */
    suspend fun call(url: String, post: Boolean = false): String = withContext(Dispatchers.IO) {
        request(url, if (post) emptyList() else null, false, null) { connection, _ -> text(connection) }
    }

    suspend fun upload(url: String, file: Upload): String = withContext(Dispatchers.IO) {
        request(url, emptyList(), true, file) { connection, _ -> text(connection) }
    }

    /** Calls [save] with the file's name, type and content. */
    suspend fun <T> download(url: String, save: (name: String?, type: String, body: InputStream) -> T): T = withContext(Dispatchers.IO) {
        request(url, null, false, null) { connection, _ ->
            val type = connection.contentType.orEmpty().substringBefore(';').trim()
            connection.inputStream.use { save(fileName(connection.getHeaderField("Content-Disposition")), type, it) }
        }
    }

    private fun <T> request(url: String, post: List<Pair<String, String>>?, multipart: Boolean, file: Upload?, read: (HttpURLConnection, String) -> T): T {
        var target = url.substringBefore('#').replace(" ", "%20")
        var body = post
        repeat(MAX_REDIRECTS) {
            if (!SiteRoutes.isSite(target)) throw ExternalRedirectException(target)
            val connection = URL(target).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                val cookies = CookieManager.getInstance()
                cookies.getCookie(target)?.let { connection.setRequestProperty("Cookie", it) }
                runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()?.let { connection.setRequestProperty("User-Agent", it) }
                // Some of the site's links only work coming from the site.
                connection.setRequestProperty("Referer", target)
                body?.let { send(connection, it, multipart, file) }
                val code = connection.responseCode
                connection.headerFields["Set-Cookie"]?.forEach { cookies.setCookie(target, it) }
                if (code in 300..399) {
                    val next = URL(URL(target), connection.getHeaderField("Location") ?: throw IOException("HTTP $code")).toString()
                    if (LOGIN.containsMatchIn(next)) throw NotLoggedInException()
                    // The site answers in http now and then; never follow it down.
                    target = if (next.startsWith("http://www.u-cursos.cl")) next.replaceFirst("http:", "https:") else next
                    body = null
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                return read(connection, target)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun send(connection: HttpURLConnection, fields: List<Pair<String, String>>, multipart: Boolean, file: Upload?) {
        connection.requestMethod = "POST"
        connection.doOutput = true
        if (!multipart) {
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val text = fields.joinToString("&") { "${SiteEncoding.encode(it.first)}=${SiteEncoding.encode(it.second)}" }
            connection.outputStream.use { it.write(text.toByteArray(Charsets.US_ASCII)) }
            return
        }
        val boundary = "----Sailer${System.nanoTime()}"
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.setChunkedStreamingMode(0)
        connection.outputStream.use { out ->
            fun write(text: String) = out.write(text.toByteArray(SiteEncoding.CHARSET))
            fun quoted(name: String) = SiteEncoding.toSiteText(name).replace("\"", "%22").replace("\r", "").replace("\n", " ")
            for ((name, value) in fields) {
                write("--$boundary\r\nContent-Disposition: form-data; name=\"${quoted(name)}\"\r\n\r\n${SiteEncoding.toSiteText(value)}\r\n")
            }
            if (file != null) {
                write("--$boundary\r\nContent-Disposition: form-data; name=\"${quoted(file.field)}\"; filename=\"${quoted(file.name)}\"\r\nContent-Type: ${file.type}\r\n\r\n")
                file.open().use { it.copyTo(out as OutputStream) }
                write("\r\n")
            }
            write("--$boundary--\r\n")
        }
    }

    private fun text(connection: HttpURLConnection): String {
        // Pages are ISO-8859-1, some of the answers to scripts UTF-8.
        val charset = CHARSET.find(connection.contentType.orEmpty())?.groupValues?.get(1)
            ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
        return connection.inputStream.use { it.readBytes() }.toString(charset)
    }

    private fun fileName(disposition: String?): String? {
        if (disposition == null) return null
        val encoded = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1)
        if (encoded != null) return java.net.URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8")
        val raw = Regex("filename=\"?([^\";]+)", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1) ?: return null
        // Headers are read as ISO-8859-1; the site writes UTF-8 names in them too.
        val bytes = raw.toByteArray(Charsets.ISO_8859_1)
        return bytes.toString(Charsets.UTF_8).takeUnless { '\uFFFD' in it } ?: raw
    }

    private companion object {
        const val TIMEOUT_MS = 20_000
        const val MAX_REDIRECTS = 6
        val CHARSET = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
        val LOGIN = Regex("u-cursos\\.cl/login")
    }
}
