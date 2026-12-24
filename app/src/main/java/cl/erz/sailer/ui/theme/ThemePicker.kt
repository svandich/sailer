package cl.erz.sailer.ui.theme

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
import cl.erz.sailer.databinding.ViewThemePickerBinding
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.settings.AppTheme
import cl.erz.sailer.settings.ThemeMode
import cl.erz.sailer.ui.SailerActivity
import com.google.android.material.button.MaterialButton
import kotlin.math.abs

/**
 * Swipes through phones that show each theme (see [ThemePreview]), with the
 * mode below. Used by ThemePickerActivity and WelcomeActivity. Its colors are
 * those of the theme in the middle, blending into the next one along with the
 * swipe; [onColors] gets them to paint the rest of the screen. Nothing is
 * stored: that's up to the screen, with [theme] and [mode].
 */
class ThemePicker(
    private val activity: SailerActivity,
    private val binding: ViewThemePickerBinding,
    savedState: Bundle?,
    private val onChoice: () -> Unit = {},
    private val onColors: (Palette) -> Unit,
) {
    private val themes = AppTheme.entries

    val theme get() = themes[binding.pager.currentItem]
    var mode = ThemeMode.of(savedState?.getString(STATE_MODE) ?: AppSettings.mode(activity).id)
        private set

    private val light = themes.map { paletteOf(it, night = false) }
    private val dark = themes.map { paletteOf(it, night = true) }

    /** As shown right now: between light and dark while the mode changes. */
    private var palettes = palettesOf(mode)
    private var modeAnimator: ValueAnimator? = null

    private var screen = ThemePreview.Screen.entries[savedState?.getInt(STATE_SCREEN) ?: 0]
    private var position = 0f
    private val previews = mutableSetOf<ThemePreview>()

    init {
        for (theme in themes) {
            binding.dots.addView(ImageView(activity).apply { setImageResource(R.drawable.theme_dot) },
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
        val start = savedState?.getInt(STATE_PAGE) ?: themes.indexOf(AppSettings.theme(activity))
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
        binding.root.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) { modeAnimator?.cancel() }
        })
    }

    fun saveState(outState: Bundle) {
        outState.putString(STATE_MODE, mode.id)
        outState.putInt(STATE_PAGE, binding.pager.currentItem)
        outState.putInt(STATE_SCREEN, screen.ordinal)
    }

    /** Writes everything again, in the language it is in by now. */
    fun showTexts() {
        binding.hint.setText(R.string.theme_hint)
        binding.modeLight.setText(R.string.mode_light)
        binding.modeDark.setText(R.string.mode_dark)
        binding.modeAuto.setText(R.string.mode_auto_short)
        for (preview in previews) {
            describe(preview)
            preview.invalidate()
        }
        showChoice()
    }

    /** What is chosen, and the colors it's shown in. */
    fun showChoice() {
        binding.name.setText(theme.title)
        binding.about.setText(theme.about)
        onChoice()
        applyColors()
    }

    private fun paletteOf(theme: AppTheme, night: Boolean): Palette {
        val configuration = Configuration(activity.resources.configuration)
        configuration.uiMode = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return Palette.of(ContextThemeWrapper(activity.createConfigurationContext(configuration), theme.style))
    }

    private fun palettesOf(mode: ThemeMode): List<Palette> {
        val night = when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            // The application's configuration is the system's: AppCompat only overrides the activities'.
            ThemeMode.AUTO -> activity.applicationContext.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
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

    /** Paints everything between the two themes the pager is at. */
    private fun applyColors() {
        val left = position.toInt().coerceIn(themes.indices)
        val right = (left + 1).coerceAtMost(themes.lastIndex)
        val p = palettes[left].blend(palettes[right], position - left)

        for (preview in previews) preview.palette = palettes[preview.tag as Int]
        binding.name.setTextColor(p.onSurface)
        binding.about.setTextColor(p.onSurfaceMuted)
        binding.hint.setTextColor(p.onSurfaceMuted)
        val usable = binding.apply.isEnabled
        binding.apply.backgroundTintList = ColorStateList.valueOf(if (usable) p.accent else p.withAlpha(p.onSurface, 0.1f))
        binding.apply.setTextColor(if (usable) p.onAccent else p.onSurfaceMuted)
        for (view in binding.modes.children) (view as MaterialButton).paintChoice(p, view.isChecked)
        binding.dots.children.forEachIndexed { i, dot ->
            val near = (1 - abs(position - i)).coerceAtLeast(0f)
            (dot as ImageView).setColorFilter(p.accentText)
            dot.alpha = 0.3f + 0.7f * near
            dot.scaleX = 0.75f + 0.25f * near
            dot.scaleY = dot.scaleX
        }
        onColors(p)
    }

    private fun nextScreen() {
        val screens = ThemePreview.Screen.entries
        screen = screens[(screen.ordinal + 1) % screens.size]
        for (preview in previews) preview.show(screen, animate = true)
    }

    private fun describe(preview: ThemePreview) {
        preview.contentDescription = activity.getString(R.string.theme_preview, activity.getString(themes[preview.tag as Int].title))
        ViewCompat.replaceAccessibilityAction(preview, AccessibilityActionCompat.ACTION_CLICK,
            activity.getString(R.string.theme_preview_next), null)
    }

    private fun buttonOf(mode: ThemeMode) = when (mode) {
        ThemeMode.LIGHT -> R.id.modeLight
        ThemeMode.DARK -> R.id.modeDark
        ThemeMode.AUTO -> R.id.modeAuto
    }

    private fun modeOf(button: Int) = ThemeMode.entries.first { buttonOf(it) == button }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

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
            preview.setOnClickListener {
                val page = preview.tag as Int
                if (page == binding.pager.currentItem) nextScreen() else binding.pager.currentItem = page
            }
            describe(preview)
            previews += preview
        }

        override fun onViewRecycled(holder: Holder) {
            previews -= holder.preview
        }
    }

    companion object {
        private const val STATE_MODE = "mode"
        private const val STATE_PAGE = "page"
        private const val STATE_SCREEN = "screen"

        /** Around each phone, in dp. */
        private const val PAGE_MARGIN = 8

        /** An outlined button that is one of several to choose from. */
        fun MaterialButton.paintChoice(p: Palette, chosen: Boolean) {
            setTextColor(if (chosen) p.accentText else p.onSurfaceMuted)
            iconTint = ColorStateList.valueOf(p.accentText)
            strokeColor = ColorStateList.valueOf(ColorUtils.blendARGB(p.background, p.onSurface, 0.25f))
            backgroundTintList = ColorStateList.valueOf(if (chosen) ColorUtils.blendARGB(p.background, p.accentText, 0.16f) else Color.TRANSPARENT)
            rippleColor = ColorStateList.valueOf(p.withAlpha(p.accentText, 0.2f))
        }
    }
}
