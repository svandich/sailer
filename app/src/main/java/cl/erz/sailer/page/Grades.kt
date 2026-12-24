package cl.erz.sailer.page

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The history says that a grade was published, without a link to it. It's
 * looked for by name in the course's grades, and only when opened: loading them
 * may mark the new ones as seen.
 */
object Grades {

    private const val MARK = "#nota="

    /** An address for the grade called [name] in the course whose history is at [history]. */
    fun address(history: String, name: String): String =
        history.substringBefore("/historial") + "/notas/" + MARK + URLEncoder.encode(name, "UTF-8")

    /** The grade that [address] is about, in the [grades] of its course. */
    fun find(address: String, grades: SitePage): Block.Item? {
        if (MARK !in address) return null
        val name = URLDecoder.decode(address.substringAfter(MARK), "UTF-8")
        val items = grades.blocks.filterIsInstance<Block.Item>()
        // There can be a "Nota Final" and a "Nota final".
        return items.singleOrNull { it.title == name } ?: items.singleOrNull { it.title.equals(name, ignoreCase = true) }
    }

    /** Where the site has the class's statistics for [grade]. */
    fun statistics(grade: Block.Item): Link? = grade.links.firstOrNull { "id_evaluacion=" in it.url }
}
