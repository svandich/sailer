package cl.erz.sailer.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AppThemeTest {
    @Test fun ids() {
        AppTheme.entries.forEach { assertEquals(it, AppTheme.of(it.id)) }
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.of(it.id)) }
        assertEquals(AppTheme.RALSEI, AppTheme.of(null))
        assertEquals(ThemeMode.DARK, ThemeMode.of(null))
    }

    @Test fun themeOfOldChoices() {
        assertEquals(AppTheme.UCURSOS, AppTheme.ofOldTheme("ucursos-light"))
        assertEquals(AppTheme.RALSEI, AppTheme.ofOldTheme("ralsei-auto"))
        listOf("auto", "focus", "focus-dark", "classic", "classic-dark").forEach { assertEquals(AppTheme.RALSEI, AppTheme.ofOldTheme(it)) }
    }

    @Test fun modeOfOldChoices() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.ofOldTheme("ucursos-light"))
        assertEquals(ThemeMode.AUTO, ThemeMode.ofOldTheme("ralsei-auto"))
        assertEquals(ThemeMode.DARK, ThemeMode.ofOldTheme("focus-dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.ofOldTheme("classic"))
        assertEquals(ThemeMode.DARK, ThemeMode.ofOldTheme("auto"))
    }
}
