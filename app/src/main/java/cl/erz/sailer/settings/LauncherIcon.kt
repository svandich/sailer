package cl.erz.sailer.settings

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import cl.erz.sailer.ui.LoginActivity

/**
 * Keeps the launcher's icon that of the chosen theme. Android can't change an
 * app's icon, only which of several launcher entries is enabled: the manifest
 * has one activity-alias per theme, all of them opening HomeActivity.
 *
 * It's changed once Sailer is out of sight, since some launchers and Android
 * versions close an app when its entry is disabled. For the same reason, not when
 * the user will be right back: with a password to paste or a file to attach.
 */
object LauncherIcon : Application.ActivityLifecycleCallbacks {

    private var visible = 0

    fun follow(app: Application) = app.registerActivityLifecycleCallbacks(this)

    override fun onActivityStarted(activity: Activity) { visible++ }

    override fun onActivityStopped(activity: Activity) {
        visible--
        if (visible > 0 || activity.isChangingConfigurations || activity is LoginActivity || isPicking(activity)) return
        update(activity.applicationContext)
    }

    /** Whether another app is open over this one, to come back with a file or a photo. */
    private fun isPicking(activity: Activity): Boolean {
        val tasks = activity.getSystemService(ActivityManager::class.java).appTasks
        return tasks.any { it.taskInfo.topActivity?.packageName.let { top -> top != null && top != activity.packageName } }
    }

    private fun update(context: Context) {
        val chosen = AppSettings.theme(context)
        // The new one first: with none enabled, launchers would take the app for gone.
        for (theme in AppTheme.entries.sortedByDescending { it == chosen }) {
            val state = when {
                (theme == chosen) == (theme == AppTheme.DEFAULT) -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                theme == chosen -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            val entry = ComponentName(context, "cl.erz.sailer.ui.${theme.launcher}")
            if (context.packageManager.getComponentEnabledSetting(entry) != state) {
                context.packageManager.setComponentEnabledSetting(entry, state, PackageManager.DONT_KILL_APP)
            }
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
