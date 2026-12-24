package cl.erz.sailer.page

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A grade's own page, which the site doesn't have: its row in the course's
 * grades, together with how the class did.
 *
 * The history says that a grade was published, without a link to it. It's
 * looked for by name in the course's grades, and only when opened: loading them
 * may mark the new ones as seen.
 */
object Grades {

    private const val MARK = "#nota="
    private val ID = Regex("[?&]id_evaluacion=(\\d+)")

    /** An address for the grade called [name] in the course whose history is at [history]. */
    fun address(history: String, name: String): String =
        history.substringBefore("/historial") + "/notas/" + MARK + URLEncoder.encode(name, "UTF-8")

    /** An address for the grade with these [statistics]: the site answers it with all the grades. */
    fun addressOf(statistics: String): String = statistics.substringBefore('#').replace("&_modal=1", "")

    /** The grade that [address] is about, in the [grades] of its course. */
    fun find(address: String, grades: SitePage): Block.Item? {
        val items = grades.blocks.filterIsInstance<Block.Item>().filter { it.grade != null }
        if (MARK !in address) {
            val id = ID.find(address)?.groupValues?.get(1) ?: return null
            return items.firstOrNull { ID.find(it.grade!!.statistics)?.groupValues?.get(1) == id }
        }
        val name = URLDecoder.decode(address.substringAfter(MARK), "UTF-8")
        // There can be a "Nota Final" and a "Nota final".
        return items.singleOrNull { it.title == name } ?: items.singleOrNull { it.title.equals(name, ignoreCase = true) }
    }

    /**
     * What to show about [item]: the grade, how the class did in it, what was
     * said about it, and then how the class did in each question.
     */
    fun page(item: Block.Item, statistics: List<Block>, statisticsLabel: String, detailLabel: String): List<Block> {
        val sections = mutableListOf<Pair<Block.Heading?, MutableList<Block>>>()
        for (block in statistics) {
            if (block is Block.Heading) sections += block to mutableListOf()
            else (sections.lastOrNull() ?: (null to mutableListOf<Block>()).also { sections += it }).second += block
        }
        // The average comes last.
        val whole = sections.lastOrNull()?.second.orEmpty()
        val (charts, figures) = whole.partition { it is Block.Charts }
        return buildList {
            add(Block.Grade(item.title, item.grade?.category.orEmpty(), item.subtitle, item.value, item.cells, item.grade?.consult))
            addAll(charts)
            if (figures.isNotEmpty()) add(Block.Heading(statisticsLabel))
            addAll(figures)
            if (item.detail.isNotBlank()) {
                add(Block.Heading(detailLabel))
                // Line breaks in what teachers write come escaped now and then.
                add(Block.Text(item.detail.replace(Regex("&lt;br ?/?&gt;"), "<br>")))
            }
            for ((heading, blocks) in sections.dropLast(1)) {
                // With a single question, it's the same as the average.
                if (blocks == whole) continue
                heading?.let(::add)
                addAll(blocks.sortedBy { it !is Block.Charts })
            }
        }
    }
}
