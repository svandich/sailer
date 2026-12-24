package cl.erz.sailer.ui.page

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Size
import cl.erz.sailer.page.SiteClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/**
 * A PDF of the site, read with Android's own renderer. It goes through a
 * temporary file that is deleted as soon as it's open: nothing is left saved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PdfDocument private constructor(private val file: ParcelFileDescriptor, private val renderer: PdfRenderer) {

    /** Protected with a password, damaged, or not a PDF at all. */
    class UnreadableException(cause: Exception) : IOException(cause)

    // PdfRenderer opens one page at a time.
    private val thread = Dispatchers.IO.limitedParallelism(1)
    private var isClosed = false

    /** Every page's size, in points. */
    lateinit var pages: List<Size>
        private set

    private suspend fun measure() = withContext(thread) {
        pages = List(renderer.pageCount) { i ->
            ensureActive()
            renderer.openPage(i).use { Size(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1)) }
        }
    }

    /** Page [index] at [width] pixels wide, or as many as fit in memory. Null once closed. */
    suspend fun render(index: Int, width: Int): Bitmap? = withContext(thread) {
        ensureActive()
        if (isClosed) return@withContext null
        val size = pages[index]
        val height = width.toDouble() * size.height / size.width
        val scale = minOf(1.0, sqrt(MAX_PIXELS / (width * height)))
        val bitmap = Bitmap.createBitmap((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        // Pages have no background of their own.
        bitmap.eraseColor(Color.WHITE)
        renderer.openPage(index).use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        bitmap
    }

    /** Closes it once whatever is being drawn is done. */
    fun close() {
        CoroutineScope(thread).launch {
            if (isClosed) return@launch
            isClosed = true
            runCatching { renderer.close() }
            runCatching { file.close() }
        }
    }

    companion object {
        private const val MAX_PIXELS = 12_000_000.0
        private const val DIR = "preview"

        suspend fun load(context: Context, url: String): PdfDocument = withContext(Dispatchers.IO) {
            val scope = this
            val temp = File(File(context.cacheDir, DIR).apply { mkdirs() }, "${System.nanoTime()}.pdf")
            var opened: PdfDocument? = null
            try {
                SiteClient(context).download(url) { _, type, body ->
                    // An expired session (or an error) answers with a page.
                    if (type == "text/html") throw SiteClient.NotLoggedInException()
                    temp.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            scope.ensureActive()
                            val read = body.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
                opened = open(ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY))
                try {
                    opened.measure()
                } catch (e: RuntimeException) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    throw UnreadableException(e)
                }
                ensureActive()
                opened.also { opened = null }
            } finally {
                withContext(NonCancellable) {
                    opened?.close()
                    // Still readable through what's already open.
                    temp.delete()
                }
            }
        }

        private fun open(file: ParcelFileDescriptor): PdfDocument = try {
            PdfDocument(file, PdfRenderer(file))
        } catch (e: Exception) {
            runCatching { file.close() }
            throw UnreadableException(e)
        }
    }
}
