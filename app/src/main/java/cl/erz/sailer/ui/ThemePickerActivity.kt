package cl.erz.sailer.ui

import android.os.Bundle
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ActivityThemePickerBinding
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.ui.theme.Palette
import cl.erz.sailer.ui.theme.ThemePicker

/** Ajustes > Tema: a [ThemePicker]. Nothing is changed until the button is pressed. */
class ThemePickerActivity : SailerActivity() {

    private lateinit var binding: ActivityThemePickerBinding
    private lateinit var picker: ThemePicker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityThemePickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        picker = ThemePicker(this, binding.picker, savedInstanceState, ::showChoice, ::paint)
        binding.picker.apply.setOnClickListener { save() }
        picker.showChoice()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        picker.saveState(outState)
    }

    private fun showChoice() {
        val inUse = picker.theme == AppSettings.theme(this) && picker.mode == AppSettings.mode(this)
        binding.picker.apply.isEnabled = !inUse
        binding.picker.apply.setText(if (inUse) R.string.theme_in_use else R.string.theme_use)
    }

    private fun paint(p: Palette) {
        binding.root.setBackgroundColor(p.background)
        window.statusBarColor = p.statusBar
        binding.toolbar.setBackgroundColor(p.toolbar)
        binding.toolbar.setTitleTextColor(p.onToolbar)
        binding.toolbar.setNavigationIconTint(p.onToolbar)
    }

    private fun save() {
        AppSettings.saveTheme(this, picker.theme, picker.mode)
        finish()
        // Recreates the screens behind this one, if it changes.
        AppSettings.applyMode(picker.mode)
    }
}
