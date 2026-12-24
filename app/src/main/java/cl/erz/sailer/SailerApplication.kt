package cl.erz.sailer

import android.app.Application
import android.webkit.WebView
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.settings.LauncherIcon

class SailerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Night mode isn't persisted by AppCompat (unlike the app language), so re-apply it every launch.
        AppSettings.migrateTheme(this)
        AppSettings.applyMode(AppSettings.mode(this))
        LauncherIcon.follow(this)
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }
}
