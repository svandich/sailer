package cl.erz.sailer.page

import cl.erz.sailer.page.PageParser.richHtml
import cl.erz.sailer.page.PageParser.text
import cl.erz.sailer.page.SiteForm.Check
import cl.erz.sailer.page.SiteForm.Choice
import cl.erz.sailer.page.SiteForm.Hidden
import cl.erz.sailer.page.SiteForm.Info
import cl.erz.sailer.page.SiteForm.Option
import cl.erz.sailer.page.SiteForm.Recipient
import cl.erz.sailer.page.SiteForm.Recipients
import cl.erz.sailer.page.SiteForm.Section
import cl.erz.sailer.page.SiteForm.Submit
import cl.erz.sailer.page.SiteForm.TextKind
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/** Reads one of the site's forms: a table with a label and its inputs per row. */
internal class FormReader(private val form: Element, private val url: String) {

    private val fields = mutableListOf<SiteForm.Field>()
    private val submits = mutableListOf<Submit>()
    private var isComplete = true

    fun read(): SiteForm {
        // Read along with the select or the date they belong to, not on their own.
        rows()
        val shown = fields.filterNot { it is Hidden }
        return SiteForm(
            action = form.absUrl("action").ifEmpty { url },
            isMultipart = form.attr("enctype").contains("multipart"),
            fields = fields.filterIsInstance<Hidden>().distinct() + shown,
            // The mail form has the same buttons under its text and at the end.
            submits = submits.distinctBy { Triple(it.name, it.value, it.group) },
            isComplete = isComplete && submits.isNotEmpty(),
        )
    }

    private fun rows() {
        val seen = mutableSetOf<Element>()
        var category = ""
        for (row in form.select("tr")) {
            if (row.parents().any { it in seen }) continue
            seen += row
            val group = groupOf(row)
            val cell = row.selectFirst("> td") ?: continue
            if (row.hasClass("separador")) {
                val note = text(cell.selectFirst("em")).replaceFirstChar(Char::uppercase)
                fields += Section(text(cell.clone().apply { select("em").remove() }).ifEmpty { note }, group, note)
                continue
            }
            val cells = row.select("> td")
            if (cells.size > 1 && row.selectFirst("> th") == null) {
                // A list with something to choose in each row, under its category.
                val columns = row.closest("table")?.select("> thead > tr > th").orEmpty()
                val group = cells.getOrNull(columns.indexOfFirst { it.hasClass("group") })
                val main = cells.firstOrNull { it.selectFirst("h1") != null } ?: cells[0]
                if (group != null && text(group) != category) {
                    category = text(group)
                    fields += Section(category)
                }
                // Only the last cell is read: anything in the others would be lost when sending.
                if (cells.dropLast(1).any { it.selectFirst("input, select, textarea") != null }) isComplete = false
                val at = fields.size
                read(cells[cells.size - 1], text(main.selectFirst("h1") ?: main), false, null)
                val note = text(main.selectFirst("h2"))
                (fields.getOrNull(at) as? Choice)?.let { fields[at] = it.copy(note = note) }
                continue
            }
            val label = text(row.selectFirst("> th"))
            read(cell, label, row.hasClass("req") || cell.selectFirst("> .req") != null, group)
        }
        // Whatever is outside the table: hidden inputs, the buttons, a reply's text.
        val rest = form.clone().apply { select("tr").remove() }
        rest.setBaseUri(form.baseUri())
        read(rest, "", rest.selectFirst(".req") != null, null)
    }

    // A block that only shows up after pressing something ("Programar Envío").
    private fun groupOf(row: Element): String? =
        row.parents().firstOrNull { it !== form && it.id().isNotEmpty() && "none" in it.attr("style") && form in it.parents() }?.id()

    private fun read(cell: Element, label: String, required: Boolean, group: String?) {
        val start = fields.size
        val boxes = cell.select("input.destinatarios, ul.integrantes input[name][type=checkbox]")
        if (boxes.size > 1) {
            fields += recipients(cell, label, required, group)
            return
        }
        val radios = mutableSetOf<String>()
        for (e in cell.select("input, select, textarea, button")) {
            val name = e.attr("name")
            val own = nearLabel(e, cell).ifEmpty { if (fields.drop(start).any { it !is Hidden }) "" else label }
            when {
                e.tagName() == "button" || e.attr("type") == "submit" -> {
                    if (e.attr("type").let { it.isEmpty() || it == "submit" }) submits += Submit(text(e).ifEmpty { e.attr("value") }, name.ifEmpty { null }, e.attr("value"), group)
                }
                e.hasClass("html_select_otro") -> Unit
                // The visible half of a date; the hidden one before it is what's sent.
                e.hasClass("date") -> Unit
                // Another way to upload files, only used to contact the developers.
                name == "_file2" -> isComplete = false
                name.isEmpty() -> if (e.attr("type") == "file") isComplete = false
                // Looks people up as you type; and lists to pick several from.
                name == "q" || (e.tagName() == "select" && e.hasAttr("multiple")) -> isComplete = false
                e.attr("type") == "hidden" && e.hasClass("_upload") -> fields += SiteForm.File(name, own, required, group, choiceOf(e, cell))
                e.attr("type") == "hidden" && e.parent()?.hasClass("calendario") == true ->
                    fields += SiteForm.Date(name, own, e.attr("value").toLongOrNull()?.takeIf { it > 0 }, required, group)
                e.attr("type") == "hidden" -> fields += Hidden(name, e.attr("value"))
                e.hasClass("hora") -> fields += SiteForm.Time(name, own, e.attr("value"), required, group)
                e.tagName() == "select" -> fields += Choice(
                    name, own, e.select("option").map { Option(it.attr("value"), text(it)) },
                    (e.selectFirst("option[selected]") ?: e.selectFirst("option"))?.attr("value"),
                    cell.selectFirst("input.html_select_otro[rel=\"$name\"]")?.attr("name"), required, group,
                )
                e.tagName() == "textarea" -> fields += SiteForm.Text(
                    name, own, e.wholeText(), if (e.hasClass("tinymce")) TextKind.RICH else TextKind.PLAIN, e.attr("placeholder"), 0, required, group,
                )
                e.attr("type") == "radio" -> if (radios.add(name)) {
                    val options = cell.select("input[type=radio][name=\"$name\"]")
                    fields += Choice(name, own.takeIf { it != text(e.closest("label")) } ?: label, options.map(::option),
                        options.firstOrNull { it.hasAttr("checked") }?.attr("value"), null, required, group, isOpen = true)
                }
                e.attr("type") == "checkbox" -> fields += Check(
                    name, text(e.closest("label")).ifEmpty { label }, e.attr("value").ifEmpty { "on" }, e.hasAttr("checked"),
                    ".hora" in e.attr("onclick"), required && e.closest(".no-req") == null, group,
                )
                e.attr("type").let { it.isEmpty() || it in TEXT_TYPES } -> fields += SiteForm.Text(
                    name, own, e.attr("value"),
                    when {
                        e.hasClass("Email") || e.attr("type") == "email" -> TextKind.EMAIL
                        e.attr("type") == "number" || e.attr("inputmode") == "numeric" -> TextKind.NUMBER
                        else -> TextKind.LINE
                    },
                    e.attr("placeholder"), e.attr("maxlength").toIntOrNull() ?: 0, required, group,
                )
                e.attr("type") !in setOf("button", "reset", "image") -> isComplete = false
            }
        }
        // "Intervalo: [date] hasta [date]" reads better as two fields of their own.
        val dates = fields.drop(start).filterIsInstance<SiteForm.Date>()
        if (dates.size == 2 && dates[1].label == UNTIL) fields[fields.indexOf(dates[0])] = dates[0].copy(label = FROM)
        if (fields.drop(start).all { it is Hidden } && label.isNotEmpty() && text(cell).isNotEmpty()) fields += info(cell, label, group)
        val note = cell.select(".ayuda").joinToString(" ", transform = ::text).trim()
        val noted = (start until fields.size).firstOrNull { fields[it] is SiteForm.Text || fields[it] is Choice }
        if (note.isNotEmpty() && noted != null) fields[noted] = when (val field = fields[noted]) {
            is SiteForm.Text -> field.copy(note = note)
            is Choice -> field.copy(note = note)
            else -> field
        }
    }

    private fun info(cell: Element, label: String, group: String?): Info {
        val links = cell.select("a.boton[href]").filterNot(PageParser::isScript).map { Link(text(it), it.absUrl("href")) }
        val image = cell.selectFirst("img.foto, img.avatar")?.absUrl("src")
        val rest = cell.clone().apply { select("a.boton, img.foto, img.avatar").remove() }
        rest.setBaseUri(cell.baseUri())
        return Info(label, if (text(rest).isEmpty()) "" else richHtml(rest), group, image, links)
    }

    /** A radio button's label, second line and the picture it would set. */
    private fun option(radio: Element): Option {
        val whole = radio.closest("label") ?: radio.parent()!!
        val title = text(whole.selectFirst("h1")).ifEmpty { text(whole) }
        val script = radio.attr("onclick")
        val image = IMAGE.find(script)?.groupValues?.get(1)
            ?: COPIED.find(script)?.let { form.getElementById(it.groupValues[1])?.selectFirst("img")?.absUrl("src") }
        return Option(radio.attr("value"), title, text(whole.selectFirst("h2")), image)
    }

    /** The radio button [input] shows up with. */
    private fun choiceOf(input: Element, cell: Element): Pair<String, String>? {
        val hidden = input.parents().takeWhile { it !== cell }.firstOrNull { "none" in it.attr("style") } ?: return null
        val radio = hidden.parent()?.takeIf { it !== cell }?.selectFirst("input[type=radio]") ?: return null
        return radio.attr("name") to radio.attr("value")
    }

    /** The words between an input and the one before it: "hasta". */
    private fun nearLabel(input: Element, cell: Element): String {
        var node: org.jsoup.nodes.Node = input
        while (node.parent() != null && node.parent() !== cell) node = node.parent()!!
        var before = node.previousSibling()
        while (before != null) {
            if (before is TextNode && before.text().isNotBlank()) return before.text().trim().replaceFirstChar(Char::uppercase)
            if (before is Element && before.tagName() !in setOf("br", "i", "style", "script")) return ""
            before = before.previousSibling()
        }
        return ""
    }

    private fun recipients(cell: Element, label: String, required: Boolean, group: String?): Recipients {
        var role = ""
        val people = mutableListOf<Recipient>()
        for (li in cell.select("li")) {
            if (li.hasClass("sep")) {
                role = text(li)
                continue
            }
            val box = li.selectFirst("input[name][type=checkbox]") ?: continue
            people += Recipient(box.attr("name"), box.attr("value").ifEmpty { "on" }, text(li.selectFirst("h1") ?: li), role, box.hasAttr("checked"))
        }
        return Recipients("", label, people, required, group)
    }

    private companion object {
        // In the site's language, like the rest of its labels.
        const val FROM = "Desde"
        const val UNTIL = "Hasta"
        // $('#avatar').html( '<img src=\'...\' />' ) and $('#avatar').html( $('#foto').html() )
        val IMAGE = Regex("""<img[^>]*src=\\?['"]([^'"\\]+)""")
        val COPIED = Regex("""\$\('#(\w+)'\)\.html\(\)""")
        val TEXT_TYPES = setOf("text", "email", "number", "url", "tel", "search")
    }
}
