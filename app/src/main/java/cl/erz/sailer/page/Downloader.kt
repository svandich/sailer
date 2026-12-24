package cl.erz.sailer.page

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Saves the site's files, with the app's session, and opens them. */
class Downloader(private val context: Context) {

    class Saved(val name: String, val uri: Uri, val type: String) {
        fun viewIntent(): Intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    suspend fun download(url: String): Saved = SiteClient(context).download(url) { name, type, body ->
        val fallback = Uri.parse(url).lastPathSegment?.takeIf { '.' in it }?.replace(Regex("^\\d{12}_[0-9A-F]+__"), "") ?: "u-cursos"
        val safeName = (name ?: fallback).replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.').ifEmpty { "u-cursos" }
        val extension = safeName.substringAfterLast('.', "").lowercase()
        val realType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: type.ifEmpty { "application/octet-stream" }
        // An expired session (or an error) answers with a page.
        if (type == "text/html" && extension != "html" && extension != "htm") throw SiteClient.NotLoggedInException()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) toDownloads(safeName, realType, body) else toAppFolder(safeName, realType, body)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun toDownloads(name: String, type: String, body: InputStream): Saved {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, type)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/U-Cursos")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("can't save")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("can't save")).use { body.copyTo(it) }
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        return Saved(name, uri, type)
    }

    // Before Android 10 the shared folder needs a permission; the app's own doesn't.
    private fun toAppFolder(name: String, type: String, body: InputStream): Saved {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "").apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { body.copyTo(it) }
        return Saved(name, FileProvider.getUriForFile(context, "${context.packageName}.files", file), type)
    }
}
