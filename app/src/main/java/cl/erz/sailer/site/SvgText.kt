package cl.erz.sailer.site

/**
 * The initials of people without a photo are an SVG of 6x6 with text in
 * `font:3px sans-serif`. AndroidSVG doesn't read that shorthand and falls back
 * to 16px, far larger than the image: the size and family are spelled out here.
 * The family is always the phone's own: file types ("PDF") ask for Arial, which
 * Android doesn't have, and AndroidSVG would draw them with serifs.
 * The text is written at a normal size and scaled down in place.
 */
object SvgText {
    private const val SIZE = 100
    private val SHORTHAND = Regex("""<text x="([\d.]+)" y="([\d.]+)" style="([^"]*?)font:([\d.]+)px [^";]+""")

    fun spellOut(svg: String): String = svg.replace(SHORTHAND) {
        val (x, y, style, size) = it.destructured
        val scale = (size.toFloatOrNull() ?: return@replace it.value) / SIZE
        """<text transform="translate($x $y) scale($scale)" style="${style}font-size:${SIZE}px;font-family:sans-serif"""
    }
}
