package cl.erz.sailer.page

import org.jsoup.Jsoup

/**
 * An institution's front page (`datos_institucion`) lists its latest news by
 * title only. The news section has the same ones in full, so the rows are
 * completed with who wrote them, when, and how they start.
 */
object News {
    private const val FRONT_PAGE = "datos_institucion"
    private const val PREVIEW_LENGTH = 140
    private val LINK = Regex("^(.*/novedades_institucion/)o/(\\d+)/?$")

    /** The section with the news that [page] lists, or null if it isn't a front page with news. */
    fun section(page: SitePage): String? {
        if (page.module != FRONT_PAGE) return null
        return page.blocks.firstNotNullOfOrNull { block -> (block as? Block.Item)?.url?.let(LINK::find)?.groupValues?.get(1) }
    }

    /** Whether some of the news in [blocks] still have only a title. */
    fun isIncomplete(blocks: List<Block>): Boolean = blocks.any { it is Block.Item && it.person == null && it.url?.let(LINK::matches) == true }

    /** [blocks] with their news completed from [section]'s posts; what isn't there stays as it is. */
    fun complete(blocks: List<Block>, section: List<Block>): List<Block> {
        val posts = section.filterIsInstance<Block.Post>().associateBy { it.id }
        return blocks.map { block ->
            val post = (block as? Block.Item)?.url?.let(LINK::find)?.let { posts[it.groupValues[2]] } ?: return@map block
            block.copy(
                subtitle = preview(post.html), person = post.person, date = post.date,
                pills = post.pills, star = post.star, isUnread = post.isUnread,
            )
        }
    }

    private fun preview(html: String): String {
        val text = PageParser.text(Jsoup.parseBodyFragment(html).body())
        return if (text.length <= PREVIEW_LENGTH) text else text.take(PREVIEW_LENGTH).substringBeforeLast(' ') + "…"
    }
}
