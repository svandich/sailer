package cl.erz.sailer.page

/**
 * The LaTeX of a post, which the site serves as an SVG at `?_textarea=latex&md5=...`.
 * It draws them white or black after its own theme, for text of [TEXT_PX].
 */
object Formula {
    /** The text size, in the SVG's pixels, that a formula is made for. */
    const val TEXT_PX = 16f

    private val PLAIN = Regex("""\b(fill|stroke)=(['"])#(?:fff|ffffff|000|000000)\2""", RegexOption.IGNORE_CASE)

    fun isFormula(url: String): Boolean = "_textarea=latex" in url

    /** [svg] in the color [hex]; what the formula itself colors stays as it is. */
    fun recolor(svg: String, hex: String): String =
        svg.replace(PLAIN) { "${it.groupValues[1]}='$hex'" }.replaceFirst("<svg ", "<svg fill='$hex' ")
}
