package cl.erz.sailer.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.settings.AppTheme

/** An activity in the chosen theme. */
abstract class SailerActivity : AppCompatActivity() {

    private lateinit var shownTheme: AppTheme

    override fun onCreate(savedInstanceState: Bundle?) {
        shownTheme = AppSettings.theme(this)
        setTheme(shownTheme.style)
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        // Changed in Ajustes meanwhile. AppCompat only recreates for the mode, not the style.
        if (AppSettings.theme(this) != shownTheme) window.decorView.post { recreate() }
    }
}
