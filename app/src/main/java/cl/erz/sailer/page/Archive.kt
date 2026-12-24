package cl.erz.sailer.page

import org.jsoup.Jsoup

/** What's inside a compressed file: the site lists it apart (`compress?id=`), each file with its own address. */
object Archive {
    private val SCRIPT = Regex("""quickAjax\(\s*'(compress\?id=\d+)'""")
    // The site's icons; it has no address for the types it doesn't know.
    private const val ICONS = "https://www.u-cursos.cl/d/images/mime/"
    private val KNOWN = setOf(
        "pdf", "png", "jpg", "gif", "txt", "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx", "odt",
        "html", "py", "m", "c", "java", "zip", "rar", "mp4", "mp3",
    )

    /** Where the list of the file shown at [url] is, if it's a compressed one. */
    fun address(html: String, url: String): String? = SCRIPT.find(html)?.let { url.substringBefore('?').substringBeforeLast('/') + "/" + it.groupValues[1] }

    fun parse(html: String, url: String): List<Block.Item> = Jsoup.parse(html, url).select("li").mapNotNull { li ->
        val link = li.selectFirst("a[href]")?.takeUnless(PageParser::isScript)
        val size = PageParser.text(li.selectFirst("em"))
        val path = PageParser.text(link).ifEmpty { PageParser.text(li.clone().apply { select("em").remove() }) }.trimEnd('/')
        if (path.isEmpty()) return@mapNotNull null
        val name = path.substringAfterLast('/')
        val address = link?.absUrl("href")?.takeIf(SiteRoutes::isSite)
        val extension = name.substringAfterLast('.', "").lowercase()
        Block.Item(
            title = name,
            subtitle = listOf(size, path.substringBeforeLast('/', "")).filter { it.isNotEmpty() }.joinToString(" · "),
            icon = ICONS + (extension.takeIf { it in KNOWN } ?: "default") + ".svg",
            download = address,
            preview = address?.let { Block.Preview(it, name) }?.takeIf { it.isPdf || it.isImage },
        )
    }
}
