package cl.erz.sailer.site

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RectF
import android.util.Base64
import android.util.LruCache
import android.webkit.CookieManager
import cl.erz.sailer.page.Formula
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.ceil

/**
 * Loads [SiteMenu] icons as square bitmaps: `data:` URLs (the page-rendered
 * glyphs) are decoded directly; anything else is fetched once over https and
 * kept on disk - the site's icon URLs are versioned (`..._v34709.svg`) or
 * content-addressed (avatars), so they never need refreshing.
 */
object SiteIcons {

    private const val DISK_DIR = "site_icons"
    private const val TIMEOUT_MS = 10_000

    private val memory = LruCache<String, Bitmap>(128)

    private val images = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    suspend fun load(context: Context, source: String, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$sizePx|$source"
        memory.get(key)?.let { return@withContext it }
        val bytes = when {
            source.startsWith("data:") -> runCatching { Base64.decode(source.substringAfter(','), Base64.DEFAULT) }.getOrNull()
            source.startsWith("https://") -> fetch(context, source)
            else -> null
        } ?: return@withContext null
        runCatching { decode(bytes, sizePx) }.getOrNull()?.also { memory.put(key, it) }
    }

    /** An image as it is, not cropped, scaled down to at most [maxPx] a side. */
    suspend fun loadImage(context: Context, source: String, maxPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "max$maxPx|$source"
        images.get(key)?.let { return@withContext it }
        val bytes = when {
            source.startsWith("data:") -> runCatching { Base64.decode(source.substringAfter(','), Base64.DEFAULT) }.getOrNull()
            source.startsWith("https://") -> fetch(context, source)
            else -> null
        } ?: return@withContext null
        runCatching {
            if (isSvg(bytes)) return@runCatching renderSvg(bytes, maxPx / 4)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > maxPx) inSampleSize *= 2
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()?.also { images.put(key, it) }
    }

    /** A [Formula] in [color] (its alpha aside), for text of [textPx], at most [maxWidth] wide. */
    suspend fun loadFormula(context: Context, source: String, color: Int, textPx: Float, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val hex = "#%06X".format(color and 0xFFFFFF)
        val key = "formula|$hex|$textPx|$maxWidth|$source"
        images.get(key)?.let { return@withContext it }
        val bytes = fetch(context, source)?.takeIf(::isSvg) ?: return@withContext null
        runCatching {
            val svg = SVG.getFromString(Formula.recolor(String(bytes), hex))
            val scale = minOf(textPx / Formula.TEXT_PX, maxWidth / svg.documentWidth)
            val width = ceil(svg.documentWidth * scale).toInt().coerceAtLeast(1)
            val height = ceil(svg.documentHeight * scale).toInt().coerceAtLeast(1)
            svg.setDocumentWidth("100%")
            svg.setDocumentHeight("100%")
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                svg.renderToCanvas(Canvas(it), RectF(0f, 0f, width.toFloat(), height.toFloat()))
            }
        }.getOrNull()?.also { images.put(key, it) }
    }

    fun clearDiskCache(context: Context) {
        memory.evictAll()
        images.evictAll()
        File(context.cacheDir, DISK_DIR).deleteRecursively()
    }

    private fun fetch(context: Context, url: String): ByteArray? {
        val file = File(File(context.cacheDir, DISK_DIR), sha256(url))
        if (file.exists()) return file.readBytes()
        return runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // Photos and message images need the session; other hosts never get it.
            if (connection.url.host == "www.u-cursos.cl") {
                connection.instanceFollowRedirects = false
                CookieManager.getInstance().getCookie(url)?.let { connection.setRequestProperty("Cookie", it) }
            }
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()?.also { bytes ->
            file.parentFile?.mkdirs()
            runCatching { file.writeBytes(bytes) }
        }
    }

    private fun decode(bytes: ByteArray, sizePx: Int): Bitmap? {
        return if (isSvg(bytes)) renderSvg(bytes, sizePx) else scaleToSquare(bytes, sizePx)
    }

    private fun isSvg(bytes: ByteArray) = String(bytes, 0, minOf(bytes.size, 512)).trimStart().startsWith("<")

    private fun renderSvg(bytes: ByteArray, sizePx: Int): Bitmap {
        val svg = SVG.getFromString(SvgText.spellOut(String(bytes)))
        if (svg.documentViewBox == null && svg.documentWidth > 0 && svg.documentHeight > 0) {
            svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
        }
        // Otherwise a fixed width/height (e.g. the role icons' 100x100) is
        // drawn at that many pixels, cropped to the bitmap, instead of scaled.
        svg.setDocumentWidth("100%")
        svg.setDocumentHeight("100%")
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(bitmap), RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()))
        return bitmap
    }

    // Center-cropped, like the site's round avatar.
    private fun scaleToSquare(bytes: ByteArray, sizePx: Int): Bitmap? {
        val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val side = minOf(source.width, source.height)
        val cropped = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true)
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
