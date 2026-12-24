package cl.erz.sailer.ui.page

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import cl.erz.sailer.R
import cl.erz.sailer.page.Downloader
import cl.erz.sailer.page.Link
import cl.erz.sailer.page.SiteClient
import cl.erz.sailer.page.SiteRoutes
import cl.erz.sailer.ui.AttendanceScannerActivity
import cl.erz.sailer.ui.CalendarActivity
import cl.erz.sailer.ui.MainActivity
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.io.IOException

/** Opens any link found on the site with whatever shows it best. */
object SiteNavigator {

    fun open(activity: AppCompatActivity, link: Link) {
        val go = {
            if (link.post != null) activity.startActivity(PageActivity.intent(activity, link.url, link.post)) else open(activity, link.url)
        }
        if (!link.needsConfirmation) return go()
        AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.page_confirm, link.label))
            .setPositiveButton(link.label) { _, _ -> go() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun open(activity: AppCompatActivity, url: String) {
        when {
            AttendanceScannerActivity.isScannerUrl(url) -> activity.startActivity(AttendanceScannerActivity.intent(activity, url))
            CalendarActivity.isCalendarUrl(url) -> activity.startActivity(CalendarActivity.intent(activity, url))
            SiteRoutes.isNative(url) -> activity.startActivity(PageActivity.intent(activity, url))
            SiteRoutes.isDownload(url) -> download(activity, url)
            SiteRoutes.isSite(url) -> openWeb(activity, url)
            else -> openOutside(activity, url)
        }
    }

    /** The site itself, in MainActivity's WebView. */
    fun openWeb(activity: AppCompatActivity, url: String) {
        activity.startActivity(
            Intent(activity, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_URL, url)
                .putExtra(MainActivity.EXTRA_IN_WEBVIEW, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    fun openOutside(activity: AppCompatActivity, url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme !in setOf("http", "https", "mailto", "tel")) return
        try {
            activity.startActivity(Intent(if (uri.scheme == "mailto") Intent.ACTION_SENDTO else Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            say(activity, activity.getString(R.string.page_no_app))
        }
    }

    fun download(activity: AppCompatActivity, url: String) {
        val progress = Snackbar.make(activity.findViewById(android.R.id.content), R.string.page_downloading, Snackbar.LENGTH_INDEFINITE)
        progress.show()
        activity.lifecycleScope.launch {
            try {
                val saved = Downloader(activity).download(url)
                progress.dismiss()
                fun view() = try {
                    activity.startActivity(saved.viewIntent())
                } catch (e: ActivityNotFoundException) {
                    say(activity, activity.getString(R.string.page_no_app))
                }
                Snackbar.make(activity.findViewById(android.R.id.content), activity.getString(R.string.page_downloaded, saved.name), Snackbar.LENGTH_LONG)
                    .setAction(R.string.page_open) { view() }
                    .show()
            } catch (e: SiteClient.ExternalRedirectException) {
                progress.dismiss()
                openOutside(activity, e.url)
            } catch (e: IOException) {
                progress.dismiss()
                say(activity, activity.getString(if (e is SiteClient.NotLoggedInException) R.string.page_error_session else R.string.page_download_failed))
            }
        }
    }

    fun say(activity: AppCompatActivity, text: String) {
        Snackbar.make(activity.findViewById(android.R.id.content), text, Snackbar.LENGTH_LONG).show()
    }
}
