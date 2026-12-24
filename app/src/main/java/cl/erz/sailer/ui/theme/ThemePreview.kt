package cl.erz.sailer.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import cl.erz.sailer.R
import cl.erz.sailer.calendar.EventColors

/**
 * A small phone showing Sailer in [palette], for ThemePickerActivity. It is
 * drawn on a [WIDTH] x [HEIGHT] canvas scaled to the view, with made-up content.
 */
class ThemePreview(context: Context) : View(context) {

    enum class Screen { FORUM, SCHEDULE, MENU }

    var palette: Palette? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private var screen = Screen.FORUM
    private var previousScreen = Screen.FORUM
    private var shown = 1f
    private var animator: ValueAnimator? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val rect = RectF()
    private val clip = Path().apply {
        addRoundRect(RectF(BEZEL, BEZEL, WIDTH - BEZEL, HEIGHT - BEZEL), 24f, 24f, Path.Direction.CW)
    }

    fun show(next: Screen, animate: Boolean) {
        if (next == screen) return
        previousScreen = screen
        screen = next
        animator?.cancel()
        if (!animate) {
            shown = 1f
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.end()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val p = palette ?: return
        val scale = minOf((width - paddingLeft - paddingRight) / WIDTH, (height - paddingTop - paddingBottom) / HEIGHT)
        canvas.save()
        canvas.translate((width - WIDTH * scale) / 2, (height - HEIGHT * scale) / 2)
        canvas.scale(scale, scale)

        canvas.box(0f, 0f, WIDTH, HEIGHT, RIM, 31f)
        canvas.box(1f, 1f, WIDTH - 1, HEIGHT - 1, FRAME, 30f)
        canvas.clipPath(clip)
        if (shown < 1f) canvas.screen(previousScreen, p)
        canvas.saveLayerAlpha(0f, 0f, WIDTH, HEIGHT, (shown * 255).toInt())
        canvas.screen(screen, p)
        canvas.restore()
        canvas.restore()
    }

    private fun Canvas.screen(screen: Screen, p: Palette) {
        drawColor(p.background)
        when (screen) {
            Screen.FORUM -> forum(p)
            Screen.SCHEDULE -> schedule(p)
            Screen.MENU -> { forum(p); menu(p) }
        }
        box(WIDTH / 2 - 32, HEIGHT - 15, WIDTH / 2 + 32, HEIGHT - 12.5f, p.withAlpha(p.onSurface, 0.6f), 2f)
    }

    private fun Canvas.bar(p: Palette, title: String, subtitle: String?, back: Boolean) {
        box(0f, 0f, WIDTH, 29f, p.statusBar)
        write("10:24", 21f, 22.5f, 9f, p.onToolbar, medium)
        box(WIDTH - 34, 15.5f, WIDTH - 22, 22.5f, p.onToolbar, 1.5f)
        box(0f, 29f, WIDTH, 73f, p.toolbar)
        if (back) {
            stroke(p.onToolbar, 1.7f)
            drawLine(20f, 51f, 32f, 51f, fill)
            drawLine(20f, 51f, 25.5f, 45.5f, fill)
            drawLine(20f, 51f, 25.5f, 56.5f, fill)
            fill.style = Paint.Style.FILL
        } else {
            for (i in -1..1) box(20f, 50.2f + i * 4, 32f, 51.8f + i * 4, p.onToolbar)
        }
        write(title, 48f, if (subtitle == null) 55.5f else 50f, 13f, p.onToolbar, medium)
        if (subtitle != null) write(subtitle, 48f, 62f, 8.5f, p.onToolbar)
        for (i in -1..1) dot(WIDTH - 24, 51f + i * 5, 1.5f, p.onToolbar)
    }

    private fun Canvas.tabs(p: Palette, labels: List<Int>, selected: Int) {
        box(0f, 73f, WIDTH, 101f, p.surface)
        val left = BEZEL + 4
        val tab = (WIDTH - 2 * left) / labels.size
        labels.forEachIndexed { i, label ->
            val on = i == selected
            write(context.getString(label), left + tab * (i + 0.5f), 90f, 9f, if (on) p.accentText else p.onSurfaceMuted,
                medium, tab - 4, Paint.Align.CENTER)
            if (on) box(left + tab * i + 4, 99f, left + tab * (i + 1) - 4, 101f, p.accentText)
        }
        box(0f, 101f, WIDTH, 101.7f, p.divider)
    }

    private fun Canvas.forum(p: Palette) {
        bar(p, context.getString(R.string.preview_forum), COURSES[0], back = false)
        tabs(p, listOf(R.string.preview_all, R.string.preview_mine), 0)
        val colors = EventColors(p, byCourse = true)
        POSTS.forEachIndexed { i, (title, author, body) ->
            val y = 102f + i * 92
            val avatar = colors.ofKind(author)
            dot(32f, y + 26, 13f, avatar.background)
            write(author.take(1), 32f, y + 30, 11f, avatar.text, medium, align = Paint.Align.CENTER)
            write(title, 54f, y + 21, 11f, p.onSurface, medium, 162f)
            write(author, 54f, y + 34, 8.5f, p.onSurfaceMuted, width = 162f)
            write(body, 54f, y + 48, 9f, p.onSurfaceMuted, width = 192f)
            box(54f, y + 58, 86f, y + 73, p.withAlpha(p.onSurface, 0.08f), 8f)
            write("${48 - i * 9}", 70f, y + 68.5f, 8f, p.onSurfaceMuted, align = Paint.Align.CENTER)
            star(236f, y + 22, if (i == 1) p.accentText else p.onSurfaceMuted, filled = i == 1)
            box(0f, y + 91.3f, WIDTH, y + 92, p.divider)
        }
        box(WIDTH - 118, HEIGHT - 68, WIDTH - 20, HEIGHT - 34, p.accent, 17f)
        write("+", WIDTH - 101, HEIGHT - 46.5f, 14f, p.onAccent, medium, align = Paint.Align.CENTER)
        write(context.getString(R.string.preview_add), WIDTH - 90, HEIGHT - 47.8f, 9.5f, p.onAccent, medium, 64f)
    }

    private fun Canvas.schedule(p: Palette) {
        bar(p, context.getString(R.string.calendar_title_personal), null, back = true)
        tabs(p, listOf(R.string.calendar_mode_agenda, R.string.calendar_mode_day, R.string.calendar_mode_week, R.string.calendar_mode_month), 2)
        val left = 34f
        val top = 142f
        val day = (WIDTH - BEZEL - left) / DAYS
        val hour = 41f
        box(left + day * TODAY, 102f, left + day * (TODAY + 1), HEIGHT, p.withAlpha(p.accent, 0.12f))
        for (d in 0 until DAYS) {
            val x = left + day * (d + 0.5f)
            if (d == TODAY) dot(x, 122f, 11f, p.accent)
            write("${21 + d}", x, 126f, 11f, if (d == TODAY) p.onAccent else p.onSurface, medium, align = Paint.Align.CENTER)
            box(left + day * d, top, left + day * d + 0.6f, HEIGHT, p.divider)
        }
        for (h in 0..9) {
            box(left, top + h * hour, WIDTH, top + h * hour + 0.6f, p.divider)
            write("%02d".format(8 + h), 21f, top + h * hour + 9, 8f, p.onSurfaceMuted, align = Paint.Align.CENTER)
        }
        val colors = EventColors(p, byCourse = true)
        for (e in EVENTS) {
            val c = colors.ofKind(CODES[e.course])
            val x = left + day * e.day + 1.5f
            val y = top + (e.start - 8) * hour + 1.5f
            val bottom = y + e.hours * hour - 3
            box(x, y, x + day - 3, bottom, c.border, 4f)
            box(x + 0.7f, y + 0.7f, x + day - 3.7f, bottom - 0.7f, c.background, 3.5f)
            write(COURSES[e.course], x + 4, y + 12, 8f, c.text, medium, day - 10)
            write(e.room, x + 4, y + 23, 8f, c.text, width = day - 10)
        }
        val now = top + 2.4f * hour
        box(left, now, WIDTH, now + 1.4f, p.now)
        dot(left, now + 0.7f, 3.2f, p.now)
    }

    private fun Canvas.menu(p: Palette) {
        drawColor(0x80000000.toInt())
        val right = 206f
        box(0f, 0f, right, HEIGHT, p.surface)
        box(0f, 0f, right, 116f, p.toolbar)
        dot(38f, 56f, 17f, p.withAlpha(p.onToolbar, 0.25f))
        write("S", 38f, 61.5f, 16f, p.onToolbar, medium, align = Paint.Align.CENTER)
        write(context.getString(R.string.app_name), 21f, 93f, 13f, p.onToolbar, medium)
        write("u-cursos.cl", 21f, 106f, 9f, p.onToolbar)

        fun row(y: Float, label: String, color: Int, icon: Int) {
            box(22f, y - 7, 34f, y + 5, icon, 3f)
            write(label, 48f, y + 3, 10.5f, color, medium, right - 58)
        }
        row(142f, context.getString(R.string.nav_home), p.onSurface, p.onSurfaceMuted)
        row(174f, context.getString(R.string.nav_schedule), p.onSurface, p.onSurfaceMuted)
        box(0f, 194f, right, 194.7f, p.divider)
        val colors = EventColors(p, byCourse = true)
        box(BEZEL + 5, 206f, right - 6, 238f, p.withAlpha(p.primary, 0.18f), 4f)
        COURSES.forEachIndexed { i, course ->
            row(223f + i * 34, course, if (i == 0) p.primary else p.onSurface, colors.ofKind(CODES[i]).text)
        }
        val end = 223f + COURSES.size * 34
        box(0f, end - 12, right, end - 11.3f, p.divider)
        row(end + 10, context.getString(R.string.nav_settings), p.onSurface, p.onSurfaceMuted)
        row(end + 42, context.getString(R.string.nav_about), p.onSurface, p.onSurfaceMuted)
    }

    private fun Canvas.box(l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f) {
        fill.color = color
        rect.set(l, t, r, b)
        if (radius == 0f) drawRect(rect, fill) else drawRoundRect(rect, radius, radius, fill)
    }

    private fun Canvas.dot(x: Float, y: Float, radius: Float, color: Int) {
        fill.color = color
        drawCircle(x, y, radius, fill)
    }

    private fun Canvas.star(x: Float, y: Float, color: Int, filled: Boolean) {
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 7f else 3f
            val a = Math.toRadians(-90.0 + i * 36)
            val px = x + r * Math.cos(a).toFloat()
            val py = y + r * Math.sin(a).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        if (filled) fill.color = color else stroke(color, 1.1f)
        drawPath(path, fill)
        fill.style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float) {
        fill.color = color
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = width
    }

    private fun Canvas.write(
        value: String, x: Float, y: Float, size: Float, color: Int, face: Typeface = Typeface.DEFAULT,
        width: Float = WIDTH, align: Paint.Align = Paint.Align.LEFT,
    ) {
        text.textSize = size
        text.typeface = face
        text.color = color
        text.textAlign = align
        val fitted = TextUtils.ellipsize(value, text, width, TextUtils.TruncateAt.END)
        drawText(fitted, 0, fitted.length, x, y, text)
    }

    private class Event(val course: Int, val day: Int, val start: Float, val hours: Float, val room: String)

    companion object {
        const val WIDTH = 270f
        const val HEIGHT = 556f
        private const val BEZEL = 8f
        private const val FRAME = 0xFF0B0E10.toInt()
        private const val RIM = 0xFF5A6268.toInt()

        // The site's own content, so it isn't translated.
        private val COURSES = listOf(
            "Electromagnetismo", "Cálculo Diferencial", "Álgebra Lineal",
            "Introducción a la Física Moderna", "Introducción a la Programación",
        )

        /** What their colors come from: codes whose hues are easy to tell apart. */
        private val CODES = listOf("FI1039", "CC1016", "MA1011", "CC1021", "CC1056")
        private val POSTS = listOf(
            Triple("Dudas para el control", "Antonia Rojas", "¿Entra la materia de la última clase?"),
            Triple("Fechas de evaluaciones", "Prof. Morales", "Estimadas y estimados, dejo aquí las fechas"),
            Triple("Apuntes de la clase 7", "Vicente Soto", "Los subí a material docente"),
            Triple("Grupo de estudio", "Camila Fuentes", "Nos juntamos el jueves en la biblioteca"),
            Triple("Cambio de sala", "Prof. Morales", "Mañana la clase es en la S19"),
        )
        private const val DAYS = 5
        private const val TODAY = 2
        private val EVENTS = listOf(
            Event(1, 0, 8.5f, 1.5f, "B01"), Event(1, 2, 8.5f, 1.5f, "B01"),
            Event(2, 1, 10f, 1.5f, "S19"), Event(2, 3, 10f, 1.5f, "S19"),
            Event(3, 0, 12f, 1.5f, "G302"), Event(3, 2, 12f, 1.5f, "G302"),
            Event(4, 1, 14.5f, 1.5f, "B010"), Event(4, 4, 14.5f, 1.5f, "B010"),
            Event(0, 4, 8.5f, 3f, "Q10"), Event(0, 2, 14.5f, 1.5f, "Q10"),
        )
    }
}
