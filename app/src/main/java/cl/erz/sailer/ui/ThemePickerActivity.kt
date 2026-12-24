package cl.erz.sailer.ui

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ActivityThemePickerBinding
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.settings.AppTheme
import cl.erz.sailer.settings.ThemeMode
import cl.erz.sailer.ui.theme.Palette
import cl.erz.sailer.ui.theme.ThemePreview
import com.google.android.material.button.MaterialButton
import kotlin.math.abs

/**
 * Picks the theme and its mode by swiping through phones that show each one
 * (see [ThemePreview]). The screen itself takes the colors of the theme in the
 * middle, blending into the next one along with the swipe. Nothing is changed
 * until the button is pressed.
 */
class ThemePickerActivity : SailerActivity() {

    private lateinit var binding: ActivityThemePickerBinding
    private val themes = AppTheme.entries

    private lateinit var mode: ThemeMode
    private lateinit var light: List<Palette>
    private lateinit var dark: List<Palette>

    /** As shown right now: between light and dark while the mode changes. */
    private lateinit var palettes: List<Palette>
    private var modeAnimator: ValueAnimator? = null

    private var screen = ThemePreview.Screen.FORUM
    private var position = 0f
    private val previews = mutableSetOf<ThemePreview>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityThemePickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        light = themes.map { paletteOf(it, night = false) }
        dark = themes.map { paletteOf(it, night = true) }
        mode = ThemeMode.of(savedInstanceState?.getString(STATE_MODE) ?: AppSettings.mode(this).id)
        screen = ThemePreview.Screen.entries[savedInstanceState?.getInt(STATE_SCREEN) ?: 0]
        palettes = palettesOf(mode)

        for (theme in themes) {
            binding.dots.addView(ImageView(this).apply { setImageResource(R.drawable.theme_dot) },
                LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginStart = dp(4); marginEnd = dp(4) })
        }

        binding.pager.adapter = PreviewAdapter()
        binding.pager.offscreenPageLimit = 1
        binding.pager.setPageTransformer { page, offset ->
            val far = abs(offset).coerceAtMost(1f)
            page.scaleX = 1 - 0.14f * far
            page.scaleY = 1 - 0.14f * far
            page.alpha = 1 - 0.45f * far
        }
        // Pages as wide as the phone, so that its neighbors peek in.
        binding.pager.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> fitPages(r - l, b - t) }
        val start = savedInstanceState?.getInt(STATE_PAGE) ?: themes.indexOf(AppSettings.theme(this))
        binding.pager.setCurrentItem(start, false)
        position = start.toFloat()
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(page: Int, offset: Float, pixels: Int) {
                position = page + offset
                applyColors()
            }

            override fun onPageSelected(page: Int) = showChoice()
        })

        binding.modes.check(buttonOf(mode))
        binding.modes.addOnButtonCheckedListener { _, id, checked -> if (checked) changeMode(modeOf(id)) }
        binding.apply.setOnClickListener { save() }

        showChoice()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_MODE, mode.id)
        outState.putInt(STATE_PAGE, binding.pager.currentItem)
        outState.putInt(STATE_SCREEN, screen.ordinal)
    }

    override fun onDestroy() {
        modeAnimator?.cancel()
        super.onDestroy()
    }

    private fun paletteOf(theme: AppTheme, night: Boolean): Palette {
        val configuration = Configuration(resources.configuration)
        configuration.uiMode = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return Palette.of(ContextThemeWrapper(createConfigurationContext(configuration), theme.style))
    }

    private fun palettesOf(mode: ThemeMode): List<Palette> {
        val night = when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            // The application's configuration is the system's: AppCompat only overrides the activities'.
            ThemeMode.AUTO -> applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }
        return if (night) dark else light
    }

    private fun fitPages(width: Int, height: Int) {
        val inner = height - 2 * dp(PAGE_MARGIN)
        val page = minOf(inner * ThemePreview.WIDTH / ThemePreview.HEIGHT + 2 * dp(PAGE_MARGIN), width * 0.8f)
        val side = ((width - page) / 2).toInt().coerceAtLeast(0)
        val list = binding.pager.getChildAt(0) as RecyclerView
        if (list.paddingLeft == side) return
        list.clipToPadding = false
        list.setPadding(side, 0, side, 0)
        // The padding moves the pages: settle on the same one again.
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(binding.pager.currentItem, 0)
        list.post { list.requestLayout() }
    }

    private fun changeMode(next: ThemeMode) {
        mode = next
        showChoice()
        val from = palettes
        val to = palettesOf(next)
        modeAnimator?.cancel()
        modeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            addUpdateListener {
                val f = it.animatedValue as Float
                palettes = if (f == 1f) to else from.zip(to) { a, b -> a.blend(b, f) }
                applyColors()
            }
            start()
        }
    }

    private fun showChoice() {
        val theme = themes[binding.pager.currentItem]
        binding.name.setText(theme.title)
        binding.about.setText(theme.about)
        val inUse = theme == AppSettings.theme(this) && mode == AppSettings.mode(this)
        binding.apply.isEnabled = !inUse
        binding.apply.setText(if (inUse) R.string.theme_in_use else R.string.theme_use)
        applyColors()
    }

    /** Paints this screen between the two themes the pager is at. */
    private fun applyColors() {
        val left = position.toInt().coerceIn(themes.indices)
        val right = (left + 1).coerceAtMost(themes.lastIndex)
        val p = palettes[left].blend(palettes[right], position - left)

        for (preview in previews) preview.palette = palettes[preview.tag as Int]
        binding.root.setBackgroundColor(p.background)
        window.statusBarColor = p.statusBar
        binding.toolbar.setBackgroundColor(p.toolbar)
        binding.toolbar.setTitleTextColor(p.onToolbar)
        binding.toolbar.setNavigationIconTint(p.onToolbar)
        binding.name.setTextColor(p.onSurface)
        binding.about.setTextColor(p.onSurfaceMuted)
        binding.hint.setTextColor(p.onSurfaceMuted)
        val usable = binding.apply.isEnabled
        binding.apply.backgroundTintList = ColorStateList.valueOf(if (usable) p.accent else p.withAlpha(p.onSurface, 0.1f))
        binding.apply.setTextColor(if (usable) p.onAccent else p.onSurfaceMuted)

        for (view in binding.modes.children) {
            val button = view as MaterialButton
            val on = button.isChecked
            button.setTextColor(if (on) p.accentText else p.onSurfaceMuted)
            button.strokeColor = ColorStateList.valueOf(ColorUtils.blendARGB(p.background, p.onSurface, 0.25f))
            button.backgroundTintList = ColorStateList.valueOf(if (on) p.withAlpha(p.accentText, 0.16f) else Color.TRANSPARENT)
            button.rippleColor = ColorStateList.valueOf(p.withAlpha(p.accentText, 0.2f))
        }
        binding.dots.children.forEachIndexed { i, dot ->
            val near = (1 - abs(position - i)).coerceAtLeast(0f)
            (dot as ImageView).setColorFilter(p.accentText)
            dot.alpha = 0.3f + 0.7f * near
            dot.scaleX = 0.75f + 0.25f * near
            dot.scaleY = dot.scaleX
        }
    }

    private fun nextScreen() {
        val screens = ThemePreview.Screen.entries
        screen = screens[(screen.ordinal + 1) % screens.size]
        for (preview in previews) preview.show(screen, animate = true)
    }

    private fun save() {
        AppSettings.saveTheme(this, themes[binding.pager.currentItem], mode)
        finish()
        // Recreates the screens behind this one, if it changes.
        AppSettings.applyMode(mode)
    }

    private fun buttonOf(mode: ThemeMode) = when (mode) {
        ThemeMode.LIGHT -> R.id.modeLight
        ThemeMode.DARK -> R.id.modeDark
        ThemeMode.AUTO -> R.id.modeAuto
    }

    private fun modeOf(button: Int) = ThemeMode.entries.first { buttonOf(it) == button }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class PreviewAdapter : RecyclerView.Adapter<PreviewAdapter.Holder>() {

        inner class Holder(val preview: ThemePreview) : RecyclerView.ViewHolder(preview)

        override fun getItemCount() = themes.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val preview = ThemePreview(parent.context)
            preview.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            val margin = dp(PAGE_MARGIN)
            preview.setPadding(margin, margin, margin, margin)
            return Holder(preview)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val preview = holder.preview
            preview.tag = position
            preview.palette = palettes[position]
            preview.show(screen, animate = false)
            preview.contentDescription = getString(R.string.theme_preview, getString(themes[position].title))
            preview.setOnClickListener {
                val page = preview.tag as Int
                if (page == binding.pager.currentItem) nextScreen() else binding.pager.currentItem = page
            }
            ViewCompat.replaceAccessibilityAction(preview, AccessibilityActionCompat.ACTION_CLICK,
                getString(R.string.theme_preview_next), null)
            previews += preview
        }

        override fun onViewRecycled(holder: Holder) {
            previews -= holder.preview
        }
    }

    private companion object {
        const val STATE_MODE = "mode"
        const val STATE_PAGE = "page"
        const val STATE_SCREEN = "screen"

        /** Around each phone, in dp. */
        const val PAGE_MARGIN = 8
    }
}
