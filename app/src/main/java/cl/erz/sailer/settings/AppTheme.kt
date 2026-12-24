package cl.erz.sailer.settings

import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatDelegate
import cl.erz.sailer.R

/** The sets of colors to choose from in Ajustes. Each has a light and a dark version, see [ThemeMode]. */
enum class AppTheme(val id: String, @StyleRes val style: Int, @StringRes val title: Int, @StringRes val about: Int) {
    RALSEI("ralsei", R.style.Theme_Sailer, R.string.theme_ralsei, R.string.theme_ralsei_about),
    UCURSOS("ucursos", R.style.Theme_Sailer_UCursos, R.string.theme_ucursos, R.string.theme_ucursos_about),

    /** The colors of the webpage. */
    CLASSIC("classic", R.style.Theme_Sailer_Classic, R.string.theme_classic, R.string.theme_classic_about),

    /** Wes Bos's editor theme. */
    COBALT2("cobalt2", R.style.Theme_Sailer_Cobalt2, R.string.theme_cobalt2, R.string.theme_cobalt2_about);

    companion object {
        val DEFAULT = RALSEI

        fun of(id: String?): AppTheme = entries.firstOrNull { it.id == id } ?: DEFAULT

        /** The theme in a choice from when it included the mode. The site's own "classic" isn't [CLASSIC]. */
        fun ofOldTheme(id: String): AppTheme = if (id.startsWith("classic")) DEFAULT else of(id.substringBefore('-'))
    }
}

/** Whether the theme is shown light, dark or as the system. */
enum class ThemeMode(val id: String, val nightMode: Int) {
    LIGHT("light", AppCompatDelegate.MODE_NIGHT_NO),
    DARK("dark", AppCompatDelegate.MODE_NIGHT_YES),
    AUTO("auto", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);

    companion object {
        val DEFAULT = DARK

        fun of(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: DEFAULT

        /** The mode in a theme choice from when both were one setting, like "ucursos-light" or the site's "focus". */
        fun ofOldTheme(id: String?): ThemeMode = when (id) {
            "focus", "classic" -> LIGHT
            else -> of(id?.substringAfter('-', ""))
        }
    }
}
