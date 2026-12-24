package cl.erz.sailer.page

import cl.erz.sailer.site.SitePlace
import org.json.JSONArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/**
 * Reads a u-cursos.cl page into a [SitePage]. Every section of the site is
 * built from the same few pieces (list tables, details tables, posts, forms,
 * tabs, filters), so this recognizes those pieces rather than each section;
 * only forums, mails, albums, posters and communities have markup of their own.
 */
object PageParser {

    class LoggedOutException : Exception("logged out")

    fun parse(html: String, url: String): SitePage {
        val doc = Jsoup.parse(html, url)
        if (doc.body().hasClass("deslogeado")) throw LoggedOutException()
        return Reader(doc, url).read()
    }

    private class Reader(doc: Document, private val url: String) {
        private val body: Element = doc.selectFirst("#body") ?: doc.body()
        // The site's own name for it: `<div id="body" class="ucursos foro focus-dark">`.
        private val module = body.classNames().firstOrNull { it != "ucursos" && !it.startsWith("focus") && !it.startsWith("classic") }.orEmpty()
        private val place = place(doc)
        // Who has read a mail: the address is in a script, to be ended with the message's id.
        private val readers = doc.select("script").firstNotNullOfOrNull { READERS.find(it.data())?.groupValues?.get(1) }

        private val tabs = mutableListOf<Tab>()
        private val actions = mutableListOf<Link>()
        private val blocks = mutableListOf<Block>()
        private var next: String? = null
        private var replyForm: SiteForm? = null
        private var conversation: List<Block.Post>? = null
        private val charts = ChartReader.extract(body)

        fun read(): SitePage {
            val posters = POSTERS.findAll(body.html()).toList().lastOrNull()?.groupValues?.get(1)
            val pdf = body.selectFirst("object[type=application/pdf][data]")?.absUrl("data").orEmpty()
            val contents = Archive.address(body.html(), url)
            body.selectFirst("main.revisar")?.let { return review(it) }
            clean()
            posters?.let(::readPosters)
            // A pop-up on the site: without the title of a page.
            val subject = text(body.selectFirst("h3#estadisticas"))
            val place = if (subject.isEmpty() || place.title.isNotEmpty()) place else place.copy(title = subject)
            walk(body)
            // An open conversation comes inside its forum's list: only it is shown, not what goes around it.
            conversation?.let { return SitePage(url, module, place, emptyList(), emptyList(), it, null, replyForm) }
            return SitePage(url, module, place, tabs, actions, preview(profile(tidy(blocks)), pdf), next, replyForm, contents)
        }

        fun people(): List<Person> = body.select("li").mapNotNull(::person)

        /** A finished test's answers, a page of questions per tab. It's an application of its own, without the site's markup. */
        private fun review(main: Element): SitePage {
            val pages = main.select("nav button[name=to]").map { button ->
                val page = button.attr("value")
                Tab(text(button.selectFirst(".mdc-tab__icon-text")).ifEmpty { page }, url.substringBefore('?') + "?id=${text(main, "id")}&pag=$page", button.hasClass("mdc-tab--active"))
            }
            val questions = main.select(".preg-wrap").map { e ->
                val points = e.selectFirst(".revisar")
                val comments = e.selectFirst(".comentarios")?.clone()?.apply { select("em").first()?.remove() }
                Block.Question(
                    number = text(e.selectFirst(".posicion h1")).replace(" ", ""),
                    html = e.selectFirst(".pregunta-pregunta")?.let(::richHtml).orEmpty(),
                    options = e.select(".mdc-form-field").map { option ->
                        val label = option.selectFirst("label")
                        val worth = text(label?.selectFirst("em"))
                        label?.select("em")?.remove()
                        Answer(text(label), worth, option.selectFirst("input[checked]") != null)
                    },
                    answer = e.selectFirst(".mdc-card__subtitle")?.let(::richHtml).orEmpty(),
                    points = text(points),
                    tone = if (points == null || text(points).isEmpty()) Tone.NONE else if (points.hasClass("conpuntos")) Tone.OK else Tone.WRONG,
                    comments = comments?.takeIf { text(it).isNotEmpty() }?.let(::richHtml).orEmpty(),
                )
            }
            val title = text(body.selectFirst(".mdc-toolbar__title")).ifEmpty { place.title }
            return SitePage(url, "tests", place.copy(title = title), pages, emptyList(), questions, null, null)
        }

        private fun text(form: Element, field: String) = form.selectFirst("input[name=$field]")?.attr("value").orEmpty()

        // --- Cleaning ---

        private fun clean() {
            // The site renders dates (and some words) once per screen size.
            body.select(".only-excel").remove()
            for (e in body.select(".only-movil")) {
                val long = e.parent()?.children()?.filter { it !== e && it.hasClass("no-movil") && it.tagName() == e.tagName() }.orEmpty()
                // A list only has room for the day; a page about one thing also says the hour.
                if (long.isNotEmpty() && e.closest("table.detalle, table.form") != null && e.closest(COMMENTS) == null) e.remove() else long.forEach { it.remove() }
            }
            for (e in body.select("em.ok:has(.tooltip)")) e.replaceWith(Element("div").addClass("pill").addClass("ok").text("✓ " + text(e)))
            body.select("td[rowspan]:has(.viz)").addClass(CHART)
            body.select("script, style, noscript, .viz, .oauth, .sidebar, .mce, object, .lista, .numeracion, .espera").remove()
            // An embedded video becomes a link to it.
            for (e in body.select("iframe[src]")) {
                val src = e.absUrl("src")
                if (src.isEmpty()) e.remove() else e.replaceWith(Element("a").attr("href", src).text(src.substringBefore('?')))
            }
        }

        /** The PDF's preview goes under the file's title. */
        private fun preview(blocks: List<Block>, pdf: String): List<Block> {
            if (!SiteRoutes.isSite(pdf)) return blocks
            val at = blocks.indexOfFirst { it is Block.Post && it.id == HEADER_ID }
            val name = (blocks.getOrNull(at) as? Block.Post)?.title.orEmpty()
            return blocks.take(at + 1) + Block.Preview(pdf, name) + blocks.drop(at + 1)
        }

        /** On someone's page, their photo and the details after it as one. */
        private fun profile(blocks: List<Block>): List<Block> {
            val head = blocks.firstOrNull() as? Block.Post
            val person = head?.person?.takeIf { module == PROFILE && head.id == HEADER_ID && head.html.isEmpty() } ?: return blocks
            val fields = blocks.drop(1).takeWhile { it is Block.Field }.map { it as Block.Field }
            return listOf(Block.Profile(person, fields)) + blocks.drop(1 + fields.size)
        }

        /** Merges and drops what's left empty once the page's scripts and buttons are gone. */
        private fun tidy(all: List<Block>): List<Block> {
            val blocks = all.toMutableList()
            // A blog entry's or a news item's page has its title apart from its text.
            val i = blocks.indexOfFirst { it is Block.Post && it.id == HEADER_ID }
            val header = blocks.getOrNull(i) as? Block.Post
            val content = blocks.getOrNull(i + 1) as? Block.Post
            if (header != null && content != null && content.title.isEmpty() && content.person == null) {
                blocks[i] = header.copy(html = listOf(header.html, content.html).filter { it.isNotEmpty() }.joinToString("<br>"))
                blocks.removeAt(i + 1)
            }
            // The statistics of a grade with a single question come twice.
            var start = blocks.indexOfFirst { it is Block.Heading }
            while (start >= 0) {
                val rest = blocks.subList(start + 1, blocks.size)
                val size = rest.indexOfFirst { it is Block.Heading } + 1
                if (size > 1 && start + size * 2 <= blocks.size && blocks.subList(start, start + size) == blocks.subList(start + size, start + size * 2)) {
                    blocks.subList(start + size, start + size * 2).clear()
                } else start = if (size == 0) -1 else start + size
            }
            return blocks.filterIndexed { at, block ->
                when (block) {
                    is Block.Heading -> block.text.isNotEmpty() && blocks.getOrNull(at + 1).let { it != null && it !is Block.Heading }
                    is Block.Text -> block.html.isNotBlank()
                    else -> true
                }
            }
        }

        // --- The page's pieces ---

        private fun walk(parent: Element) {
            val inline = StringBuilder()
            fun flush() {
                val html = inline.toString().trim().replace(EDGE_BREAKS, "").trim()
                inline.clear()
                if (Jsoup.parse(html).let { it.text().any(Char::isLetterOrDigit) || it.selectFirst("img") != null }) blocks += Block.Text(html)
            }
            for (node in parent.childNodes().toList()) {
                if (node is TextNode) {
                    inline.append(node.outerHtml())
                    continue
                }
                val e = node as? Element ?: continue
                if (e.tagName() in INLINE && !e.hasClass("boton") && e.selectFirst(".boton, form, table, ul") == null) {
                    if (e.tagName() != "a" || !isScript(e)) inline.append(richHtml(e, outer = true))
                    continue
                }
                flush()
                block(e)
            }
            flush()
        }

        private fun block(e: Element) {
            val style = e.attr("style").replace(" ", "")
            when {
                e.id() == "formulario" && e.selectFirst("#id_mensaje") != null -> replyForm = e.selectFirst("form")?.let(::form)
                ChartReader.isChart(e) -> charts[e.id()]?.let { blocks += it }
                "display:none" in style && e.selectFirst("form") == null -> return
                e.hasClass("mascota") -> blocks += Block.Empty(text(e))
                e.`is`("ul.modulo, ul.submodulo") -> e.select("> li > a[href]").filterNot(::isScript).also {
                    // An item's own tabs ("Detalle", "Editar") matter more than its section's.
                    if (e.hasClass("submodulo") && it.isNotEmpty()) tabs.clear()
                }.forEach {
                    tabs += Tab(text(it), it.absUrl("href"), it.parent()?.hasClass("sel") == true)
                }
                e.`is`("ul.paginas") -> pages(e)
                e.hasClass("boton") -> button(e)
                e.tagName() == "form" -> formElement(e)
                e.id() == "filtros" || e.`is`("div.filtros") -> links(e)
                e.`is`("div[id^=raiz_]") -> thread(e)
                e.`is`("div.post") -> post(e)
                e.`is`("div.msg") -> mail(e)
                e.hasClass("comunidad") -> community(e)
                e.hasClass("album") -> album(e)
                e.hasClass("avatars") -> photos(e)
                e.`is`("div.resultado") -> result(e)
                e.`is`("div.objeto") -> header(e)
                e.`is`("ul.alternativas") -> poll(e)
                e.tagName() == "table" -> table(e)
                e.tagName() == "ul" || e.tagName() == "ol" -> list(e)
                e.tagName() == "a" -> if (e.hasClass("filtrar")) return else walk(e)
                HEADINGS.matches(e.tagName()) || e.`is`("p.resultado") -> blocks += Block.Heading(heading(e))
                e.`is`("p, .info, .warn, .wrong, .ok, .box, pre, blockquote") -> notice(e)
                else -> walk(e)
            }
        }

        // "Detalle <em>8</em>": how many follow.
        private fun heading(e: Element): String {
            val count = e.selectFirst("> em")?.takeIf { em -> text(em).let { it.isNotEmpty() && it.all(Char::isDigit) } } ?: return text(e)
            val copy = e.clone().apply { select("> em").remove() }
            return "${text(copy)} (${text(count)})".trim()
        }

        private fun notice(e: Element) {
            if (e.selectFirst("table, form, ul.objetos, .boton") != null) return walk(e)
            val html = richHtml(e)
            if (text(e).isNotEmpty() || e.selectFirst("img") != null) blocks += Block.Text(html, tone(e))
        }

        private fun pages(e: Element) {
            next = next ?: e.selectFirst("li.siguiente a[href]")?.absUrl("href")
        }

        private fun button(e: Element) {
            if (e.tagName() != "a" || isScript(e)) return
            val href = e.absUrl("href")
            val label = text(e).ifEmpty { return }
            // "Borrar" shows even while there's nothing to delete yet.
            if (Regex("[?&]id=$").containsMatchIn(href)) return
            actions += Link(label, href, needsConfirmation = e.hasClass("confirm") || e.hasClass("borrar"))
        }

        // A block of links that filter the page (news categories).
        private fun links(e: Element) {
            val current = url.substringBefore('#')
            val options = e.select("a[href]").filterNot(::isScript).map { Tab(text(it), it.absUrl("href"), it.absUrl("href") == current) }
            if (options.size < 2) return
            val all = Tab("", current.substringBefore('?'), options.none { it.isSelected })
            blocks += Block.Filter("", listOf(all) + options)
        }

        // --- Tables ---

        private fun table(table: Element) {
            val isDetails = table.hasClass("detalle") || table.hasClass("form") || table.selectFirst("> tbody > tr > th") != null
            shares(table)?.let { blocks += it } ?: if (isDetails) details(table) else rows(table)
        }

        /** A table with a pie chart of its first rows, in a cell as tall as all of them. */
        private fun shares(table: Element): Block.Shares? {
            val rows = table.select("> tbody > tr")
            val chart = rows.firstOrNull()?.select("> td[rowspan]")?.lastOrNull()?.takeIf { it.hasClass(CHART) } ?: return null
            val count = chart.attr("rowspan").toIntOrNull() ?: return null
            val shares = rows.take(count).map { row ->
                val value = row.selectFirst("> td")
                val number = text(value?.selectFirst("h1"))
                Share(text(row.selectFirst("> th")), number.replace(',', '.').toFloatOrNull() ?: return null, number, tone(row.selectFirst("> th")))
            }
            val (foot, totals) = rows.drop(count).partition { it.hasClass("foot") }
            val main = foot.singleOrNull() ?: return null
            return Block.Shares(
                label = text(main.selectFirst("> th")),
                value = text(main.selectFirst("> td h1")),
                shares = shares,
                totals = totals.map { Cell(text(it.selectFirst("> th")), text(it.selectFirst("> td"))) },
                notes = main.select("> td h2").map { text(it).replace("( ", "(").replace(" )", ")") },
            )
        }

        private fun details(table: Element) {
            for (row in table.select("> tbody > tr")) {
                val label = text(row.selectFirst("> th"))
                row.selectFirst("> th.avatar img")?.let {
                    blocks += Block.Post(id = HEADER_ID, title = "", url = null, date = "", html = "", person = Person(it.attr("alt"), it.absUrl("src"), null))
                }
                val value = row.selectFirst("> td") ?: continue
                if (row.hasClass("separador")) {
                    blocks += Block.Heading(text(value))
                    continue
                }
                val chart = value.selectFirst("div")?.takeIf(ChartReader::isChart)?.let { charts[it.id()] }
                if (chart != null) {
                    blocks += if (chart is Block.Shares) chart.copy(label = label) else chart
                    continue
                }
                // "Compartir" is in the app's own menu.
                if (value.selectFirst("ul.social") != null) continue
                val files = value.select("a.file, a.download").map { Link(text(it).ifEmpty { it.attr("data-name") }, it.absUrl("href")) }
                if (files.isNotEmpty()) {
                    files.forEach { blocks += Block.Item(title = it.label, subtitle = label, download = it.url) }
                    continue
                }
                if (value.selectFirst("li.objetoflex") != null) {
                    // "y 82 más...": brings the whole list.
                    val more = value.select("li:not(.objetoflex) a[href]").firstNotNullOfOrNull { a ->
                        SCRIPT_URL.find(a.attr("href"))?.let { Link(text(a), resolve(a, it.groupValues[1])) }
                    }
                    val (people, others) = value.select("li").map { (if (it.hasClass("objetoflex")) person(it) else null) to text(it) }.partition { it.first != null }
                    val rest = others.map { it.second }.filter { it.isNotEmpty() && it != more?.label }
                    blocks += Block.Field(label, rest.joinToString("<br>", transform = ::escape), people.mapNotNull { it.first }, more)
                    continue
                }
                value.selectFirst(COMMENTS)?.let {
                    comments(label, it)
                    continue
                }
                val statuses = value.select("a.status_on, a.status_off")
                if (statuses.isNotEmpty()) continue
                value.select(".boton[href]").forEach(::button)
                value.select(".boton, .stats").remove()
                // A course's name and code are the same every year: its link tells which one it is.
                value.selectFirst("h1 a[href]")?.let { semester(it.absUrl("href")) }?.let { value.selectFirst("h2")?.appendText(" · $it") }
                val html = richHtml(value)
                if (text(value).isNotEmpty() || value.selectFirst("img") != null) blocks += Block.Field(label, html)
            }
        }

        /** What people wrote under a blog entry, as messages of their own. */
        private fun comments(label: String, list: Element) {
            val comments = list.select("> li").mapNotNull { li ->
                val content = li.selectFirst(".texto") ?: return@mapNotNull null // The box to write one.
                Block.Post(
                    id = li.id(), title = "", url = null, person = person(li), date = text(li.selectFirst("h2")),
                    html = richHtml(content.selectFirst(".ta") ?: content),
                )
            }
            if (comments.isEmpty()) return
            blocks += Block.Heading("$label (${comments.size})")
            blocks += comments
        }

        private class Column(val label: String, val isMain: Boolean, val isSkipped: Boolean)

        private fun rows(table: Element) {
            val columns = table.select("> thead > tr").lastOrNull()?.select("> th")?.map { th ->
                val label = text(th.selectFirst("h1") ?: th)
                Column(
                    label = label,
                    isMain = th.hasClass("responsive-main"),
                    isSkipped = th.hasClass("no-movil") || th.hasClass("nodownload") || th.hasClass("opciones") || NUMBER_COLUMN.matches(label),
                )
            }.orEmpty()
            for (row in table.select("> tbody > tr")) {
                val cells = row.select("> td")
                if (row.hasClass("separador")) {
                    // How many rows follow: visible already.
                    row.select("em").filter { text(it).all(Char::isDigit) }.forEach { it.remove() }
                    blocks += Block.Heading(cells.joinToString(" ") { text(it) }.trim())
                    continue
                }
                if (cells.isEmpty()) continue
                val switches = if (module == CHANNELS) cells.select("a.status_on, a.status_off") else emptyList<Element>()
                if (switches.isNotEmpty()) {
                    blocks += Block.Switches(text(cells.first()), switches.mapNotNull { a ->
                        val column = cells.indexOfFirst { a in it.allElements }
                        val target = SCRIPT_URL.find(a.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
                        Switch(columns.getOrNull(column)?.label.orEmpty(), a.hasClass("status_on"), resolve(a, target))
                    })
                    continue
                }
                blocks += row(row, cells, columns)
            }
            if (module == STATISTICS) for (row in table.select("> tfoot > tr")) {
                var column = 0
                val cells = row.select("> td").map { cell -> column.also { column += cell.attr("colspan").toIntOrNull() ?: 1 } to text(cell) }
                if (cells.isNotEmpty()) blocks += Block.Item(title = cells.first().second, cells = cells.drop(1).map { (at, value) -> Cell(columns.getOrNull(at)?.label.orEmpty(), value) })
            }
        }

        private fun row(row: Element, cells: List<Element>, columns: List<Column>): Block.Item {
            val skipped = cells.indices.filter { columns.getOrNull(it)?.isSkipped == true || cells[it].selectFirst("> input[type=checkbox]") != null }.toSet()
            val shown = cells.indices.filterNot { it in skipped }
            val mainIndex = shown.firstOrNull { columns.getOrNull(it)?.isMain == true }
                // A test's state has a heading; its name, only a link.
                ?: shown.firstOrNull { module in STATED && cells[it].selectFirst("a[href]") != null }
                ?: shown.firstOrNull { cells[it].selectFirst("h1") != null }
                ?: shown.firstOrNull() ?: 0
            val main = cells[mainIndex]
            val grade = row.selectFirst("a.stats[href*=id_evaluacion]")?.takeIf { module == "notas" }?.let {
                GradeInfo((blocks.lastOrNull { block -> block is Block.Heading } as? Block.Heading)?.text.orEmpty(), it.absUrl("href"), contact(row).firstOrNull())
            }

            var person: Person? = null
            var date = ""
            var value: Cell? = null
            val others = mutableListOf<Cell>()
            val state = mutableListOf<String>()
            var parts = emptyList<Part>()
            val pills = pills(main).toMutableList()
            for (i in shown) {
                if (i == mainIndex) continue
                val cell = cells[i]
                if (cell.selectFirst("> a.salir.confirm") != null) continue
                val label = columns.getOrNull(i)?.label.orEmpty()
                val writer = if (cell.selectFirst("img.avatar, a.usuario") != null) person(cell) else null
                if (writer != null) {
                    person = person ?: writer
                    date = date.ifEmpty { text(cell.selectFirst("h2")) }
                    continue
                }
                pills += pills(cell)
                cell.select(".pill, form, .tooltip").remove()
                if (cell.selectFirst("a.status_on, a.status_off") != null) continue
                if (module in STATED && cell.selectFirst("h2") != null) {
                    val notes = cell.select("h1 em").map(::text)
                    cell.select("h1 em").remove()
                    state += (listOf(text(cell.selectFirst("h1"))) + notes).filter { it.isNotEmpty() }.joinToString(" · ")
                    state += text(cell.selectFirst("h2"))
                    continue
                }
                cell.selectFirst("> .likert")?.let { bar ->
                    // Without a title it's only the space that centers it.
                    parts = bar.select("> div[title]").map {
                        val (answer, count) = it.attr("title").let { title -> title.substringBeforeLast(':').trim() to title.substringAfterLast(':').trim() }
                        Part(answer, count.toFloatOrNull() ?: 0f, color = ChartReader.color(it.attr("style")))
                    }
                    others += parts.map { Cell(it.label, it.amount.toInt().toString()) }
                }
                val head = cell.selectFirst("h1") ?: cell.takeIf { it.selectFirst("h2") == null }
                val headText = head?.let(::text).orEmpty().ifEmpty { if (cell.selectFirst("i.fa-check") != null) "✓" else "" }
                val cellTone = tone(cell).takeIf { it != Tone.NONE } ?: head?.selectFirst("span[class]")?.let(::tone) ?: Tone.NONE
                val whole = listOf(headText, text(cell.selectFirst("h2"))).filter { it.isNotEmpty() }
                if (whole.isEmpty()) continue
                // Attendance: how each class went is all its row has to say.
                if (head?.hasClass("strong") == true || (module == ATTENDANCE && cellTone != Tone.NONE)) value = Cell(label, headText, cellTone)
                else others += Cell(label, whole.joinToString(" · "), cellTone)
            }
            // Whoever takes attendance sees how many there were of each, not how they did.
            val counts = shown.filter { it != mainIndex && module == ATTENDANCE && cells[it].selectFirst("> h1") != null }
                .map { Triple(columns.getOrNull(it)?.label.orEmpty(), text(cells[it]), tone(cells[it])) }
            if (counts.size > 1 && counts.all { (_, count, _) -> count.toIntOrNull() != null }) {
                parts = counts.map { (label, count, tone) -> Part(label, count.toFloat(), tone) }.filter { it.amount > 0 }
                others.clear()
                others += parts.map { Cell(it.label, it.amount.toInt().toString(), it.tone) }
                value = null
            }
            // "Cerrar Sesión": an action of the row, in a column of its own.
            val actions = row.select("> td > a.salir.confirm[href]").filterNot(::isScript).map { Link(text(it), it.absUrl("href"), needsConfirmation = true) }
            val item = item(main, person, date, pills)
            return item.copy(
                url = grade?.let { Grades.addressOf(it.statistics) } ?: item.url,
                grade = grade,
                links = item.links.filterNot { it.url == grade?.statistics } + actions,
                subtitle = (listOf(item.subtitle) + state).filter { it.isNotEmpty() }.joinToString("\n"),
                value = value, cells = others, parts = parts,
                isUnread = row.hasClass("nuevo") || row.hasClass("new"),
            )
        }

        // --- Rows ---

        /** The item in [e]: its first `h1` is the title, `h2`s say more about it. */
        private fun item(e: Element, writer: Person? = null, date: String = "", pills: List<Pill> = pills(e)): Block.Item {
            val heading = e.selectFirst("h1")
            val star = star(e)
            val download = e.selectFirst("a.download[href]")?.takeUnless(::isScript)?.absUrl("href")
            val site = e.select("a.hover[href^=http], a.link[href^=http]").firstOrNull()?.absUrl("href")
            val links = e.select("a.stats[href]").map { Link(text(it), it.absUrl("href")) } + contact(e) +
                // The user's groups in a course.
                e.select(".grupos a[href]").map { Link(text(it), it.absUrl("href")) }
            val detail = e.select("p.detalle, dl.detalle").joinToString("<br>") { d ->
                d.select("dt").forEach { it.tagName("b") }
                d.select("dd").forEach { it.tagName("p") }
                richHtml(d).trim()
            }
            val image = e.selectFirst((if (module == STATISTICS) "img.icono, " else "") + "h1 img.icono, .cargo > img.icono, h1 img.preview")?.absUrl("src")
                // A course under its faculty's logo, the same in all of them: what the person is in it says more.
                ?.let { logo -> if ("/instituciones/" in logo) role(e)?.icon ?: logo else logo }
            val person = writer ?: person(e)
            val views = text(e.selectFirst(".lecturas"))
            val copy = e.clone()
            copy.select(".pill, .star, a.opcion, .opcion, .download, .tooltip, .lecturas, p.detalle, dl.detalle, form, .hover, .reportar").remove()
            val title = copy.selectFirst("h1")
            val emphasis = title?.select("em")?.map(::text)?.filter { it.isNotEmpty() }.orEmpty()
            title?.select("em")?.remove()
            val target = (heading ?: e.takeIf { module in STATED || module == STATISTICS })?.select("a[href]")?.firstOrNull { !isScript(it) && !it.hasClass("opcion") && !it.hasClass("star") && !it.hasClass("download") && !it.hasClass("hover") }
            val subtitle = (copy.select("h2").map(::text) + copy.select("ul.profes li").map(::text)).filter { it.isNotEmpty() }.joinToString("\n")
            return Block.Item(
                title = title?.let(::text) ?: text(copy),
                url = target?.absUrl("href"),
                subtitle = subtitle,
                person = person,
                date = date,
                icon = image,
                pills = pills + emphasis.map { Pill(if (it.all(Char::isDigit)) "💬 $it" else it) } + listOfNotNull(views.takeIf { it.isNotEmpty() }?.let { Pill("👁 $it") }),
                detail = detail,
                download = download,
                star = star,
                links = links + listOfNotNull(site?.let { Link(it.removePrefix("https://").removePrefix("http://").substringBefore('/'), it) }),
            )
        }

        // "Contactar" / "Consultar...": opens the mail form with this person or topic filled in.
        private fun contact(e: Element): List<Link> = e.select("form[id^=correo_]").map { form ->
            Link(text(form.selectFirst("a")), form.absUrl("action"), form.select("input[name]").map { it.attr("name") to it.attr("value") })
        }

        private fun list(e: Element) {
            for (li in e.children()) {
                if (li.tagName() != "li") {
                    block(li)
                    continue
                }
                val nested = li.children().firstOrNull { it.tagName() == "ul" && it.className() != "opciones" }
                // Semesters: the page comes with one of them open, and each link opens another.
                val opener = li.children().firstOrNull()?.takeIf { li.id().isNotEmpty() && it.tagName() == "a" && it.attr("href").startsWith("?id=${li.id()}") }
                when {
                    opener != null -> {
                        val start = blocks.size
                        nested?.let(::list)
                        val inside = blocks.subList(start, blocks.size)
                        val rows = inside.map { if (it is Block.Item) it.copy(isNested = true) else it }
                        inside.clear()
                        blocks += Block.Fold(text(opener), opener.absUrl("href").substringBefore('#'), rows.takeIf { nested != null }, isOpen = nested != null)
                    }
                    li.selectFirst("h1") != null -> blocks += withByline(li)
                    nested != null -> {
                        blocks += Block.Heading(li.children().takeWhile { it !== nested }.joinToString(" ") { text(it) })
                        list(nested)
                    }
                    li.selectFirst("a[href]")?.let { !isScript(it) } == true -> {
                        val a = li.selectFirst("a[href]")!!
                        blocks += Block.Item(title = text(a), url = a.absUrl("href"), subtitle = text(li).removePrefix(text(a)).trim(), icon = li.selectFirst("img.icono")?.absUrl("src"))
                    }
                    text(li).isNotEmpty() -> blocks += Block.Text("• " + richHtml(li))
                }
            }
        }

        /** A row whose `h2` says who published it: the history, the stars. */
        private fun withByline(e: Element): Block.Item {
            val date = text(e.selectFirst("h1 em"))
            e.select("h1 em").remove()
            val item = item(e, date = date)
            val by = item.person?.name
            val subtitle = if (by == null) item.subtitle else item.subtitle.removePrefix("Por ").removePrefix(by).trim().removePrefix("en ")
            val where = e.selectFirst("h2 a[href]:not(.usuario)")
            val isGrade = module == "historial" && "/servicios/notas_" in item.icon.orEmpty()
            val url = item.url ?: if (isGrade) Grades.address(url, item.title) else null
            return item.copy(url = url, subtitle = subtitle, links = item.links + listOfNotNull(where?.let { Link(text(it), it.absUrl("href")) }))
        }

        private fun result(e: Element) {
            val date = text(e.selectFirst("h2 .tiempo_rel"))
            e.select("h2 .tiempo_rel").remove()
            val writer = person(e)
            val item = item(e, writer = writer, date = date)
            val place = text(e.select("h2 a[href]:not(.usuario)").lastOrNull())
            blocks += item.copy(subtitle = listOf(place, text(e.selectFirst(".r"))).filter { it.isNotEmpty() }.joinToString("\n"))
        }

        private fun community(e: Element) {
            val about = text(e.selectFirst(".desc"))
            val facts = e.select("ul.meta li").map(::text).filter { it.isNotEmpty() }.joinToString(" · ")
            blocks += Block.Item(
                title = text(e.selectFirst("h1")),
                url = e.selectFirst("a:has(h1)")?.absUrl("href"),
                subtitle = listOf(text(e.selectFirst("h2")), about, facts).filter { it.isNotEmpty() }.joinToString("\n"),
                links = e.select(".opciones a.boton[href]").filterNot(::isScript).map { Link(text(it), it.absUrl("href"), needsConfirmation = true) },
            )
        }

        private fun album(e: Element) {
            val lines = e.textNodes().map { it.text().trim() }
            // "En este álbum aparece(n):" and their names.
            val people = e.select("> a.usuario").joinToString(", ", transform = ::text)
            val shown = lines.lastOrNull { it.endsWith(":") }.orEmpty()
            blocks += Block.Item(
                title = text(e.selectFirst("h2")),
                url = e.selectFirst("a[href]")?.absUrl("href"),
                subtitle = listOf(lines.firstOrNull { line -> line.any(Char::isDigit) }.orEmpty(), if (people.isEmpty()) "" else "$shown $people")
                    .filter { it.isNotEmpty() }.joinToString("\n"),
                date = text(e.selectFirst(".tiempo_rel")),
                icon = e.selectFirst("img")?.absUrl("src"),
            )
        }

        private fun photos(e: Element) {
            val photos = e.select(".foto").mapNotNull { f ->
                val img = f.selectFirst("img") ?: return@mapNotNull null
                val thumbnail = img.absUrl("src")
                Photo(thumbnail, thumbnail.replace("/r/t_", "/r/"), text(f), null)
            }
            if (photos.isNotEmpty()) blocks += Block.Photos(photos)
        }

        // The posters page fills itself in from JSON.
        private fun readPosters(json: String) {
            blocks += runCatching { posters(json, url) }.getOrDefault(emptyList())
        }

        private fun poll(e: Element) {
            for (li in e.select("> li")) {
                val bar = li.selectFirst(".porcentaje") ?: return walk(e)
                val percent = text(bar.selectFirst("span"))
                bar.selectFirst("span")?.remove()
                val count = text(li.selectFirst("em"))
                li.select("em").remove()
                blocks += Block.Bar(
                    label = text(li.children().firstOrNull()),
                    value = listOf(count, percent).filter { it.isNotEmpty() }.joinToString(" · "),
                    percent = percent.removeSuffix("%").replace(',', '.').toFloatOrNull() ?: 0f,
                    tone = tone(bar.selectFirst(".bar")),
                )
            }
        }

        // --- Messages ---

        /** The title of a page about one thing. */
        private fun header(e: Element) {
            if (e.selectFirst("h1")?.text().isNullOrBlank() && e.selectFirst("h2")?.text().isNullOrBlank()) return
            val writer = person(e)
            val date = text(e.selectFirst(".tiempo_rel"))
            e.select(".tiempo_rel").remove()
            val item = item(e, writer = writer, date = date)
            val rest = if (writer == null) item.subtitle else item.subtitle.replace(writer.name, "").replace(Regex("^(por|Por)?\\s*(por)?\\s*"), "").trim()
            blocks += Block.Post(
                id = HEADER_ID, title = item.title, url = null, person = writer, date = date, html = escape(rest),
                pills = item.pills, star = item.star, links = item.links,
            )
        }

        private fun post(e: Element) {
            val content = e.selectFirst(".msg") ?: e
            val h2 = e.selectFirst("h2")
            blocks += Block.Post(
                id = e.attr("data-id"),
                title = text(e.selectFirst("h1 > a[href]:not(.star)")),
                url = e.selectFirst("h1 > a[href]:not(.star)")?.absUrl("href"),
                person = person(e),
                date = text(h2?.selectFirst(".tiempo_rel")),
                html = richHtml(content),
                pills = h2?.let(::pills).orEmpty() + listOfNotNull(text(e.selectFirst("span.lecturas")).takeIf { it.isNotEmpty() }?.let { Pill("👁 $it") }),
                star = star(e),
                isUnread = e.hasClass("nuevo") || e.hasClass("new"),
            )
        }

        private fun thread(e: Element) {
            val head = e.selectFirst("> .sticky")
            val title = text(e.selectFirst("#mensaje-titulo"))
            val id = e.id().removePrefix("raiz_")
            // The list shows each conversation as a row; its own page shows them all.
            val open = OPEN_THREAD.find(url)?.groupValues?.get(1)
            val messages = e.select("div.msg[id^=mensaje_]")
            if (open == null) {
                val counts = e.select("h1 em").map { Pill((if (it.hasClass("lecturas")) "👁 " else "💬 ") + text(it)) }
                blocks += Block.Item(
                    title = title,
                    url = messages.firstOrNull()?.selectFirst("a.permalink")?.absUrl("href"),
                    subtitle = text(messages.firstOrNull()?.selectFirst(".ta")).take(PREVIEW_LENGTH),
                    person = head?.let(::person),
                    date = text(head?.selectFirst("h2 .tiempo_rel")),
                    pills = head?.let(::pills).orEmpty() + counts,
                    star = head?.let(::star),
                    isUnread = e.hasClass("new"),
                )
                return
            }
            if (messages.none { it.id() == "mensaje_$open" }) return
            val depths = HashMap<String, Int>()
            val authors = HashMap<String, Person?>()
            val posts = mutableListOf<Block.Post>()
            for (m in messages) {
                val messageId = m.id().removePrefix("mensaje_")
                val parent = m.selectFirst("ul.menu a[href^=#mensaje_]")?.attr("href")?.removePrefix("#mensaje_")
                val depth = if (messageId == id) 0 else (depths[parent] ?: 0) + 1
                depths[messageId] = depth
                val isRoot = messageId == id
                val byline = if (isRoot) head else m.selectFirst(".autor")
                val face = m.selectFirst(".texto > img.avatar")
                val author = byline?.let(::person)
                authors[messageId] = author
                posts += Block.Post(
                    id = messageId,
                    title = if (isRoot) title else "",
                    url = null,
                    person = author?.copy(avatar = author.avatar ?: face?.absUrl("src")),
                    date = text(byline?.selectFirst(".tiempo_rel")),
                    html = m.selectFirst(".ta")?.let(::richHtml).orEmpty(),
                    depth = depth,
                    star = byline?.let(::star),
                    isUnread = m.hasClass("nuevo") || m.hasClass("connuevo") || (isRoot && e.hasClass("new")),
                    canReply = m.selectFirst("a[href*=responder]") != null,
                    answers = if (depth > 1) authors[parent]?.name.orEmpty() else "",
                    isByStarter = !isRoot && author?.url != null && author.url == authors[id]?.url,
                )
            }
            conversation = posts
        }

        private fun mail(e: Element) {
            val content = e.selectFirst(".texto") ?: return
            val author = e.selectFirst(".autor")
            blocks += Block.Post(
                id = e.id(), title = "", url = null,
                person = author?.let(::person) ?: author?.let { Person(text(it.selectFirst("h1")), null, null) },
                date = text(author?.selectFirst("h2")),
                html = content.selectFirst(".ta")?.let(::richHtml) ?: richHtml(content),
                pills = listOfNotNull(e.selectFirst("a.lecturas")?.takeIf { text(it).isNotEmpty() }?.let { a ->
                    val message = READERS_OF.find(a.attr("href"))?.groupValues?.get(1)
                    Pill("👁 ${text(a)}", people = if (readers == null || message == null) null else resolve(a, readers + message))
                }),
                links = e.select("ul.opciones a[href]").filter { !isScript(it) && !it.hasClass("toggleable") }.map { Link(text(it), it.absUrl("href")) },
            )
        }

        // --- Forms ---

        private fun formElement(e: Element) {
            val isPost = e.attr("method").equals("post", ignoreCase = true)
            val select = e.selectFirst("select[onchange*=submit]")
            val search = e.selectFirst("input[type=text][name]")
            val radios = e.select("input[type=radio][onclick*=submit]")
            when {
                isPost && e.id().startsWith("correo_") -> return
                isPost -> {
                    blocks += Block.Form(form(e))
                    e.select("a.boton.borrar[href]").forEach(::button)
                }
                select != null -> filter(e, select.attr("name"), select.select("option").map { Triple(it.attr("value"), text(it), it.hasAttr("selected")) }, text(e.selectFirst("label")))
                radios.isNotEmpty() -> filter(e, radios.first()!!.attr("name"), radios.map { Triple(it.attr("value"), text(it.parent()), it.hasAttr("checked")) }, "")
                search != null -> blocks += Block.Search(search.attr("placeholder"), search.attr("value"), formUrl(e, search.attr("name"), null), search.attr("name"))
                else -> walk(e)
            }
        }

        private fun filter(form: Element, name: String, options: List<Triple<String, String, Boolean>>, label: String) {
            val current = options.indexOfFirst { it.third }.coerceAtLeast(0)
            blocks += Block.Filter(label, options.mapIndexed { i, (value, text, _) -> Tab(text, formUrl(form, name, value), i == current) })
        }

        /** Where a GET form goes with [name] set to [value], or left out. */
        private fun formUrl(form: Element, name: String, value: String?): String {
            val base = form.absUrl("action").ifEmpty { url }.substringBefore('#').substringBefore('?')
            val fields = form.select("input[type=hidden][name]").filter { it.attr("name") != name }.map { it.attr("name") to it.attr("value") } +
                listOfNotNull(value?.let { name to it })
            return if (fields.isEmpty()) base else "$base?" + fields.joinToString("&") { "${SiteEncoding.encode(it.first)}=${SiteEncoding.encode(it.second)}" }
        }

        private fun form(e: Element): SiteForm = FormReader(e, url).read()

        // --- Bits ---

        private fun person(e: Element): Person? {
            val a = e.selectFirst("a.usuario") ?: e.selectFirst("h1 a[href*=/usuario/]")
            val avatar = e.selectFirst("img.avatar, img.foto")
            val name = text(a).ifEmpty { avatar?.attr("alt").orEmpty() }
            if (name.isEmpty()) return null
            return Person(name, avatar?.absUrl("src")?.ifEmpty { null }, a?.absUrl("href"), role(e))
        }

        /** An icon next to the name or, where a conversation starts, only a class around the photo. */
        private fun role(e: Element): Role? {
            e.selectFirst("img.cargo[src]")?.let { return Role(it.attr("title"), it.absUrl("src")) }
            val id = e.selectFirst("div.cargo[class*=cargo-]")?.classNames()?.firstNotNullOfOrNull { ROLE_CLASS.find(it)?.groupValues?.get(1) } ?: return null
            val icon = "https://static.u-cursos.cl/images/cargos/$id.svg"
            // The class has no accents; someone else's icon on the page may have the full name.
            val name = e.ownerDocument()?.select("img.cargo[title]")?.firstOrNull { it.absUrl("src") == icon }?.attr("title")
            return Role(name ?: id.replace('_', ' ').replaceFirstChar(Char::uppercase), icon)
        }

        private fun star(e: Element): Star? {
            val a = e.selectFirst("a.star") ?: return null
            val target = SCRIPT_URL.find(a.attr("href"))?.groupValues?.get(1) ?: return null
            return Star(a.hasClass("on"), resolve(a, target))
        }

        private fun pills(e: Element): List<Pill> = e.select(".pill").map { Pill(text(it), tone(it)) }.filter { it.text.isNotEmpty() }

        private fun resolve(e: Element, href: String): String = org.jsoup.internal.StringUtil.resolve(e.baseUri(), href)
    }

    // --- Shared ---

    // .../<institution>/<year>/<semester>/<code>/<section>/, a course's own page.
    private val COURSE_ROOT = Regex("^https://(?:www\\.)?u-cursos\\.cl/[^/]+/(\\d{4})/(\\d+)/[^/]+/\\d+/?$")

    /** "Otoño 2026", as the site's menu names it; null if [url] isn't a course's (communities have semester 0). */
    private fun semester(url: String): String? {
        val (year, number) = COURSE_ROOT.find(url)?.destructured ?: return null
        val name = when (number) {
            "1" -> "Otoño"
            "2" -> "Primavera"
            "3" -> "Verano"
            else -> return null
        }
        return "$name $year"
    }

    /** Everyone in the list that [Block.Field.more] or [Pill.people] answers with. */
    fun people(html: String, url: String): List<Person> = Reader(Jsoup.parse(html, url), url).people()

    /** The star the site answers with after changing one. */
    fun star(html: String, url: String): Star? {
        val a = Jsoup.parseBodyFragment(html, url).selectFirst("a.star") ?: return null
        val target = SCRIPT_URL.find(a.attr("href"))?.groupValues?.get(1) ?: return null
        return Star(a.hasClass("on"), org.jsoup.internal.StringUtil.resolve(url, target))
    }

    /** Same as SitePlace.EXTRACT_JS, for pages read here instead of in a WebView. */
    private fun place(doc: Document): SitePlace {
        val head = doc.selectFirst("#navigation-wrapper > .curso h1")?.clone()
        head?.select("ul, a.menu_curso")?.remove()
        return SitePlace(
            title = text(head).ifEmpty { doc.title().substringBefore(" :: ") },
            sections = doc.select("ul.modulos > li > a[href]").map {
                SitePlace.Section(text(it), it.absUrl("href"), it.selectFirst("img")?.absUrl("src"), it.parent()?.hasClass("sel") == true)
            },
            actions = doc.select("#menu_curso a[href]").map { SitePlace.Action(text(it), it.absUrl("href")) },
        )
    }

    /** Posters, also loaded page by page as the list scrolls (`?p=1`). */
    fun posters(json: String, url: String): List<Block> {
        val list = JSONArray(json)
        return (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            fun fragment(name: String) = Jsoup.parseBodyFragment(o.optString(name), url).body()
            val author = o.optJSONObject("autor")
            val link = Jsoup.parseBodyFragment(author?.optString("link").orEmpty(), url).selectFirst("a")
            val date = fragment("fecha_c").apply { select(".no-movil, .only-excel").remove() }
            val image = fragment("img").selectFirst("img")
            val site = o.optString("url")
            val title = org.jsoup.parser.Parser.unescapeEntities(o.optString("t"), false)
            Block.Post(
                id = o.optString("id"),
                title = title,
                url = org.jsoup.internal.StringUtil.resolve(url, "detalle?id=${o.optString("id")}"),
                person = link?.let { a -> Person(text(a), Jsoup.parseBodyFragment(author?.optString("avatar").orEmpty(), url).selectFirst("img")?.absUrl("src"), a.absUrl("href")) },
                date = text(date),
                html = image?.let { "<img src=\"${escape(it.absUrl("data-src").ifEmpty { it.absUrl("src") })}\">" }.orEmpty(),
                isUnread = o.optInt("nuevo") == 1,
                links = if (site.startsWith("http")) listOf(Link(site.substringAfter("://").substringBefore('/'), site)) else emptyList(),
            )
        }
    }

    internal fun text(e: Element?): String = e?.text()?.replace('\u00a0', ' ')?.replace(SPACES, " ")?.trim().orEmpty()

    internal fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    internal fun isScript(a: Element): Boolean = a.attr("href").let { it.startsWith("javascript:") || it.startsWith("#") || it.isEmpty() }

    internal fun tone(e: Element?): Tone = when {
        e == null -> Tone.NONE
        e.hasClass("ok") -> Tone.OK
        e.hasClass("wrong") -> Tone.WRONG
        e.hasClass("warn") || e.hasClass("warning") -> Tone.WARN
        e.hasClass("info") -> Tone.INFO
        else -> Tone.NONE
    }

    /** [e]'s HTML reduced to what a TextView can show, with absolute URLs. */
    internal fun richHtml(e: Element, outer: Boolean = false): String {
        val copy = Jsoup.parseBodyFragment(if (outer) e.outerHtml() else e.html(), e.baseUri()).body()
        copy.select(".opciones, .star, a.opcion, .tooltip, .reportar, input, button, select, form").remove()
        copy.select("img").forEach { img ->
            // Decorations next to a name or a link.
            if (img.hasClass("icono") || img.hasClass("cargo") || img.hasClass("avatar")) img.remove()
            // Formulas and diagrams keep their source code in data-src; other images, their address.
            else img.attr("src", if ("_textarea=" in img.attr("src")) img.absUrl("src") else img.absUrl("data-src").ifEmpty { img.absUrl("src") }).removeAttr("class")
        }
        copy.select("a[href]").forEach { if (isScript(it)) it.unwrap() else it.attr("href", it.absUrl("href")) }
        // TextViews have no tables: a line per row.
        copy.select("tr").forEach { row ->
            row.select("td, th").forEachIndexed { i, cell -> if (i > 0) cell.prependText("  ·  ") }
            row.append("<br>")
        }
        copy.select("table, thead, tbody, tfoot, tr, td, th").unwrap()
        return copy.html()
    }

    const val HEADER_ID = "header"
    private const val PROFILE = "datos_usuario"
    private const val CHANNELS = "mis_canales"
    private const val PREVIEW_LENGTH = 140
    private val SPACES = Regex("\\s+")
    private val EDGE_BREAKS = Regex("^(\\s*<br>\\s*)+|(\\s*<br>\\s*)+$")
    private val INLINE = setOf("a", "b", "i", "em", "strong", "span", "u", "small", "br", "img", "label")
    private val HEADINGS = Regex("h[1-6]")
    private val NUMBER_COLUMN = Regex("N[º°o]?", RegexOption.IGNORE_CASE)
    // The first argument of the site's quickAjax('...') / sendStatus('...') links.
    private val SCRIPT_URL = Regex("(?:quickAjax|sendStatus)\\(\\s*'([^']+)'")
    // A forum message's own page (`foro/o/<id>` redirects here).
    private val READERS = Regex("function lecturas\\(.*?quickAjax\\(\\s*'([^']+)'\\s*\\+", RegexOption.DOT_MATCHES_ALL)
    private val READERS_OF = Regex("lecturas\\(\\s*(\\d+)")
    private const val COMMENTS = "ul#comentarios"
    // Marks where a chart was once its scripts are gone.
    private const val CHART = "sailer-chart"
    private const val ATTENDANCE = "asistencias2"
    private const val STATISTICS = "estadisticas_curso"
    // Lists where each row says how it's going, and until when.
    private val STATED = setOf("tests", "coevaluaciones")
    private val ROLE_CLASS = Regex("^cargo-([a-z0-9_]+)$")
    private val OPEN_THREAD = Regex("[?&]id_mensaje=(\\d+)")
    private val POSTERS = Regex("appendAfiches\\(\\s*(\\[.*?\\])\\s*\\);", RegexOption.DOT_MATCHES_ALL)
}
