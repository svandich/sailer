package cl.erz.sailer.ui.theme

import android.content.Context
import android.graphics.Color
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import cl.erz.sailer.R

/**
 * Every color Sailer's own drawing uses, resolved from the current theme.
 * Code that paints (custom views, programmatic chips, pills) takes its colors
 * from here instead of hardcoding them or checking night mode, so that a
 * user-built theme (a few chosen colors, see docs/plan.md "Theming") only has to
 * change what [of] returns.
 */
data class Palette(
    @ColorInt val primary: Int,
    @ColorInt val accent: Int,
    @ColorInt val onAccent: Int,
    @ColorInt val accentText: Int,
    @ColorInt val background: Int,
    @ColorInt val surface: Int,
    @ColorInt val onSurface: Int,
    @ColorInt val onSurfaceMuted: Int,
    @ColorInt val divider: Int,
    @ColorInt val stripe: Int,
    @ColorInt val warnContainer: Int,
    @ColorInt val onWarnContainer: Int,
    @ColorInt val now: Int,
    @ColorInt val ok: Int,
    @ColorInt val wrong: Int,
    @ColorInt val info: Int,
    @ColorInt val toolbar: Int,
    @ColorInt val onToolbar: Int,
    @ColorInt val statusBar: Int,
    /** [SeaView]'s water: the primary color, or the blue of [info] where that is red. */
    @ColorInt val sea: Int,
    /** The boat of the logo. */
    @ColorInt val mainsail: Int,
    @ColorInt val jib: Int,
    @ColorInt val hull: Int,
) {
    /** Whether content sits on a dark background - decided by the colors, not by night mode. */
    val isDark: Boolean get() = ColorUtils.calculateLuminance(background) < 0.5

    /** [color] at [alpha] (0-1), for tints and highlights. */
    fun withAlpha(@ColorInt color: Int, alpha: Float): Int = ColorUtils.setAlphaComponent(color, (alpha * 255).toInt())

    /** These colors on their way to [other]'s: 0 is this palette, 1 the other. */
    fun blend(other: Palette, fraction: Float): Palette {
        if (fraction <= 0f) return this
        if (fraction >= 1f) return other
        fun mix(from: Int, to: Int) = ColorUtils.blendARGB(from, to, fraction)
        return Palette(
            primary = mix(primary, other.primary),
            accent = mix(accent, other.accent),
            onAccent = mix(onAccent, other.onAccent),
            accentText = mix(accentText, other.accentText),
            background = mix(background, other.background),
            surface = mix(surface, other.surface),
            onSurface = mix(onSurface, other.onSurface),
            onSurfaceMuted = mix(onSurfaceMuted, other.onSurfaceMuted),
            divider = mix(divider, other.divider),
            stripe = mix(stripe, other.stripe),
            warnContainer = mix(warnContainer, other.warnContainer),
            onWarnContainer = mix(onWarnContainer, other.onWarnContainer),
            now = mix(now, other.now),
            ok = mix(ok, other.ok),
            wrong = mix(wrong, other.wrong),
            info = mix(info, other.info),
            toolbar = mix(toolbar, other.toolbar),
            onToolbar = mix(onToolbar, other.onToolbar),
            statusBar = mix(statusBar, other.statusBar),
            sea = mix(sea, other.sea),
            mainsail = mix(mainsail, other.mainsail),
            jib = mix(jib, other.jib),
            hull = mix(hull, other.hull),
        )
    }

    companion object {
        fun of(context: Context): Palette {
            val theme = context.theme
            fun color(@AttrRes attr: Int): Int {
                val a = theme.obtainStyledAttributes(intArrayOf(attr))
                return try { a.getColor(0, 0xFF888888.toInt()) } finally { a.recycle() }
            }
            val primary = color(androidx.appcompat.R.attr.colorPrimary)
            val info = color(R.attr.sailerInfo)
            return Palette(
                primary = primary,
                accent = color(androidx.appcompat.R.attr.colorAccent),
                onAccent = color(R.attr.sailerOnAccent),
                accentText = color(R.attr.sailerAccentText),
                background = color(android.R.attr.windowBackground),
                surface = color(R.attr.sailerSurface),
                onSurface = color(R.attr.sailerOnSurface),
                onSurfaceMuted = color(R.attr.sailerOnSurfaceMuted),
                divider = color(R.attr.sailerDivider),
                stripe = color(R.attr.sailerStripe),
                warnContainer = color(R.attr.sailerWarnContainer),
                onWarnContainer = color(R.attr.sailerOnWarnContainer),
                now = color(R.attr.sailerNow),
                ok = color(R.attr.sailerOk),
                wrong = color(R.attr.sailerWrong),
                info = info,
                toolbar = color(R.attr.sailerToolbar),
                onToolbar = color(R.attr.sailerOnToolbar),
                statusBar = color(androidx.appcompat.R.attr.colorPrimaryDark),
                sea = if (Color.red(primary) > Color.blue(primary) && Color.red(primary) > Color.green(primary)) info else primary,
                mainsail = color(R.attr.sailerMainsail),
                jib = color(R.attr.sailerJib),
                hull = color(R.attr.sailerHull),
            )
        }
    }
}
