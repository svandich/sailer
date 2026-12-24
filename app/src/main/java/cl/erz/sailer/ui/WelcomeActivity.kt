package cl.erz.sailer.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import androidx.activity.addCallback
import androidx.core.view.WindowCompat
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ActivityWelcomeBinding
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.ui.theme.Palette
import cl.erz.sailer.ui.theme.SeaView
import cl.erz.sailer.ui.theme.ThemePicker
import cl.erz.sailer.ui.theme.ThemePicker.Companion.paintChoice
import com.google.android.material.button.MaterialButton
import kotlin.math.sin

/**
 * The first time Sailer is opened: choose the language, then the theme, then
 * on to [LoginActivity], with the boat sailing from one to the next.
 *
 * It handles language and mode changes itself (see the manifest) instead of
 * being recreated, which would cut the animations.
 */
class WelcomeActivity : SailerActivity() {

    private lateinit var binding: ActivityWelcomeBinding
    private lateinit var picker: ThemePicker
    private lateinit var language: String
    private lateinit var palette: Palette
    private var onThemePage = false
    private var isSailing = false

    /** The letters of the title ride the waves once they have landed. */
    private var lettersLanded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWelcomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        language = AppSettings.language()
        onThemePage = savedInstanceState?.getBoolean(STATE_THEME_PAGE) ?: false

        for (letter in getString(R.string.app_name)) {
            val view = layoutInflater.inflate(R.layout.item_welcome_letter, binding.title, false) as TextView
            view.text = letter.toString()
            binding.title.addView(view)
        }
        // Room for the boat, between the modes and the button.
        binding.picker.apply.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = dp(64f).toInt() }

        picker = ThemePicker(this, binding.picker, savedInstanceState, onColors = ::paint)
        for ((button, value) in languages()) button.setOnClickListener { chooseLanguage(value) }
        binding.languageNext.setOnClickListener { goToTheme() }
        binding.themeBack.setOnClickListener { goToLanguage() }
        binding.picker.apply.setOnClickListener { goToLogin() }
        onBackPressedDispatcher.addCallback(this) {
            if (onThemePage) goToLanguage() else finish()
        }
        showTexts()

        binding.sea.onFrame = { phase ->
            if (lettersLanded) binding.title.children.forEachIndexed { i, letter ->
                letter.translationY = dp(3f) * sin(phase * 1.6f - i * 0.7f)
            }
        }
        binding.languagePage.visibility = if (onThemePage) View.INVISIBLE else View.VISIBLE
        binding.themePage.visibility = if (onThemePage) View.VISIBLE else View.INVISIBLE
        if (savedInstanceState != null) {
            binding.root.post { binding.sea.scene = if (onThemePage) themeScene() else languageScene() }
            lettersLanded = binding.sea.moves
        } else {
            binding.root.post(::arrive)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_THEME_PAGE, onThemePage)
        picker.saveState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::binding.isInitialized) return
        // Into the new language: out, change, back in.
        val texts = listOf(binding.subtitle, binding.languageLabel, binding.languageNext)
        if (!binding.sea.moves || onThemePage) return showTexts()
        texts.forEachIndexed { i, view ->
            view.animate().alpha(0f).translationY(-dp(8f)).setStartDelay(0).setDuration(120).withEndAction {
                if (i == 0) showTexts()
                view.translationY = dp(8f)
                view.animate().alpha(1f).translationY(0f).setDuration(220).start()
            }.start()
        }
    }

    private fun showTexts() {
        binding.subtitle.setText(R.string.welcome_subtitle)
        binding.languageLabel.setText(R.string.welcome_language)
        binding.languageAuto.setText(R.string.option_auto_language)
        binding.languageNext.setText(R.string.welcome_next)
        binding.themeLabel.setText(R.string.welcome_theme)
        binding.themeBack.contentDescription = getString(R.string.scanner_back)
        binding.picker.apply.setText(R.string.welcome_next)
        picker.showTexts()
    }

    private fun languages() = listOf(binding.languageEs to "es", binding.languageEn to "en", binding.languageAuto to AppSettings.AUTO)

    private fun chooseLanguage(value: String) {
        if (value == language || isSailing) return
        language = value
        paintLanguages()
        val button = languages().first { it.second == value }.first
        button.scaleX = 0.96f
        button.scaleY = 0.96f
        button.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(350).setInterpolator(OvershootInterpolator(4f)).start()
        AppSettings.applyLanguage(value)
    }

    private fun paintLanguages() {
        for ((button, value) in languages()) {
            button.paintChoice(palette, value == language)
            if (value != language) button.setTextColor(palette.onSurface)
            button.setIconResource(if (value == language) R.drawable.ic_check else 0)
            button.isSelected = value == language
        }
    }

    private fun paint(p: Palette) {
        palette = p
        binding.root.setBackgroundColor(p.background)
        binding.sea.palette = p
        window.statusBarColor = p.background
        window.navigationBarColor = SeaView.waterColor(p)
        WindowCompat.getInsetsController(window, binding.root).isAppearanceLightStatusBars = !p.isDark
        for (letter in binding.title.children) (letter as TextView).setTextColor(p.onSurface)
        binding.subtitle.setTextColor(p.accentText)
        binding.languageLabel.setTextColor(p.onSurfaceMuted)
        binding.themeLabel.setTextColor(p.onSurface)
        binding.themeBack.imageTintList = ColorStateList.valueOf(p.onSurface)
        binding.languageNext.backgroundTintList = ColorStateList.valueOf(p.accent)
        binding.languageNext.setTextColor(p.onAccent)
        paintLanguages()
    }

    // --- The voyage ---

    /** The boat takes the room between the languages and the button, which is little on small screens. */
    private fun languageScene(): SeaView.Scene {
        val height = binding.root.height / density
        val top = binding.languageAuto.bottom / density
        val boat = ((binding.languageNext.top / density - top) * 0.8f).coerceIn(40f, 112f)
        return SeaView.Scene(water = minOf(height * 0.27f, height - top - boat).coerceAtLeast(84f), boatX = 0.5f, boatSize = boat, sky = 1f)
    }

    private fun themeScene() = SeaView.Scene(water = 92f, boatX = 0.5f, boatSize = 46f, sky = 0f)

    /** The boat comes in, the title falls letter by letter and the languages rise. */
    private fun arrive() {
        val sea = binding.sea
        sea.scene = languageScene().copy(boatX = -0.25f, sky = 0f)
        if (!sea.moves) {
            sea.scene = languageScene()
            return
        }
        isSailing = true
        sea.sailTo(languageScene(), 1900, DecelerateInterpolator(1.6f)) { isSailing = false }
        binding.title.children.forEachIndexed { i, letter ->
            letter.alpha = 0f
            letter.translationY = -dp(120f)
            letter.rotation = if (i % 2 == 0) -35f else 35f
            letter.animate().alpha(1f).translationY(0f).rotation(0f).setStartDelay(500L + i * 80).setDuration(650)
                .setInterpolator(OvershootInterpolator(2.2f))
                .withEndAction { if (i == binding.title.childCount - 1) lettersLanded = true }.start()
        }
        val rising = listOf(binding.subtitle, binding.languageLabel, binding.languageEs, binding.languageEn, binding.languageAuto, binding.languageNext)
        rising.forEachIndexed { i, view -> view.enter(0f, dp(70f), 1150L + i * 90) }
    }

    private fun goToTheme() {
        if (isSailing) return
        onThemePage = true
        turn(binding.languagePage, binding.themePage, themeScene(), forward = true)
    }

    private fun goToLanguage() {
        if (isSailing) return
        onThemePage = false
        turn(binding.themePage, binding.languagePage, languageScene(), forward = false)
    }

    /** Leaves one page behind and brings the other in, as if the boat had sailed to it. */
    private fun turn(from: ViewGroup, to: ViewGroup, scene: SeaView.Scene, forward: Boolean) {
        val side = if (forward) 1 else -1
        val width = binding.root.width.toFloat()
        isSailing = true
        binding.sea.sailTo(scene, SAIL_MILLIS) { isSailing = false }
        if (!binding.sea.moves) {
            from.visibility = View.INVISIBLE
            to.visibility = View.VISIBLE
            return
        }
        from.animate().translationX(-side * width).alpha(0f).rotation(-side * 4f).setDuration(480)
            .setInterpolator(AccelerateInterpolator()).withEndAction {
                from.visibility = View.INVISIBLE
                from.reset()
            }.start()
        to.visibility = View.VISIBLE
        to.children.forEachIndexed { i, view -> view.enter(side * width, 0f, 330L + i * 90) }
    }

    /** Off the right edge; LoginActivity brings the boat back in from the left, on the same water. */
    private fun goToLogin() {
        if (isSailing) return
        isSailing = true
        AppSettings.saveTheme(this, picker.theme, picker.mode)
        AppSettings.setWelcomed(this)
        AppSettings.applyMode(picker.mode)
        if (binding.sea.moves) {
            binding.themePage.animate().translationY(-dp(60f)).alpha(0f).setDuration(420).setInterpolator(AccelerateInterpolator()).start()
        }
        binding.sea.sailTo(LoginActivity.SCENE.copy(boatX = 1.2f), 1000, AccelerateInterpolator(1.4f)) {
            startActivity(Intent(this, LoginActivity::class.java).putExtra(LoginActivity.EXTRA_SEA_PHASE, binding.sea.phase))
            finish()
            @Suppress("DEPRECATION") // Its replacement needs Android 14.
            overridePendingTransition(0, 0)
        }
    }

    private fun View.reset() {
        translationX = 0f
        translationY = 0f
        rotation = 0f
        alpha = 1f
    }

    private fun View.enter(fromX: Float, fromY: Float, delay: Long) {
        alpha = 0f
        translationX = fromX
        translationY = fromY
        animate().alpha(1f).translationX(0f).translationY(0f).setStartDelay(delay).setDuration(600)
            .setInterpolator(OvershootInterpolator(0.9f)).start()
    }

    private val density get() = resources.displayMetrics.density
    private fun dp(value: Float) = value * density

    private companion object {
        const val STATE_THEME_PAGE = "theme_page"
        const val SAIL_MILLIS = 1000L
    }
}
