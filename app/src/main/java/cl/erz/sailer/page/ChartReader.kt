package cl.erz.sailer.page

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element

/** Reads the data of the site's charts (Google Charts and Chart.js) out of the scripts that draw them. */
internal object ChartReader {

    private const val CLASS = "sailer-viz"

    /**
     * Leaves in place of each chart in [body] an element for [isChart]; the
     * result has what goes there, by its id. Call before scripts are removed.
     */
    fun extract(body: Element): Map<String, Block> {
        val found = mutableMapOf<String, Block>()
        fun put(block: Block, place: Element) {
            val id = "$CLASS-${found.size}"
            found[id] = block
            place.replaceWith(Element("div").addClass(CLASS).attr("id", id))
        }
        val scripts = body.select("script").map { it.data() }
        fun scriptOf(id: String) = if (id.isEmpty()) null else scripts.firstOrNull { "'$id'" in it }

        // "Por Día", "Por Semana": the same chart several times, all but one hidden.
        val switch = body.selectFirst("ul.filtros:has(input[type=radio][onclick*=.g])")
        val views = body.select("div.g:has(.viz)")
        if (switch != null && views.isNotEmpty()) {
            val labels = switch.select("label").map(PageParser::text)
            val charts = views.mapIndexedNotNull { i, view -> scriptOf(view.selectFirst(".viz")!!.id())?.let { bars(it, labels.getOrElse(i) { "" }) } }
            views.remove()
            if (charts.isNotEmpty()) put(Block.Charts(charts), switch) else switch.remove()
        }
        for (e in body.select(".viz")) {
            // PageParser reads these from the table around them.
            if (e.closest("td[rowspan]") != null) continue
            scriptOf(e.id())?.let { pie(it) ?: histogram(it) }?.let { put(it, e) }
        }
        for (e in body.select(".chart:has(> canvas)")) scriptOf(e.selectFirst("canvas")!!.id())?.let(::radar)?.let { put(it, e) }
        return found
    }

    fun isChart(e: Element) = e.hasClass(CLASS)

    private class Table(val columns: List<String>, val rows: List<JSONArray>, val colors: List<String>) {
        fun number(row: Int, column: Int) = rows[row].optDouble(column, 0.0).toFloat().takeUnless(Float::isNaN) ?: 0f
    }

    private fun table(script: String): Table? = runCatching {
        val columns = JSONArray(COLUMNS.find(script)!!.groupValues[1])
        val rows = JSONArray(ROWS.find(script)!!.groupValues[1])
        val colors = COLORS.find(script)?.groupValues?.get(1)?.let(::JSONArray)
        Table(
            (0 until columns.length()).map { columns.getJSONObject(it).optString("label") },
            (0 until rows.length()).map(rows::getJSONArray),
            colors?.let { c -> (0 until c.length()).map(c::getString) }.orEmpty(),
        )
    }.getOrNull()

    private fun pie(script: String): Block.Shares? {
        if (TYPE.find(script)?.groupValues?.get(1) != "PieChart") return null
        val table = table(script) ?: return null
        val shares = table.rows.mapIndexed { i, row ->
            val amount = table.number(i, 1)
            Share(row.getString(0).trim(), amount, plain(amount), tone(table.colors.getOrNull(i)))
        }
        return Block.Shares(label = "", value = plain(shares.sumOf { it.amount.toDouble() }.toFloat()), shares = shares, totals = emptyList(), notes = emptyList())
    }

    /** The grades of a class, "curso", and the bar with the user's, "estudiante". */
    private fun histogram(script: String): Block.Charts? {
        if (TYPE.find(script)?.groupValues?.get(1) != "BarChart") return null
        val table = table(script)?.takeIf { it.rows.isNotEmpty() && it.columns.size == 3 && it.columns[2] == "estudiante" } ?: return null
        val series = (1..2).map { column -> Series(table.columns[column], table.rows.indices.map { table.number(it, column) }) }
        return Block.Charts(listOf(Chart("", table.rows.map { it.getString(0).trim() }, series, isHistogram = true)))
    }

    /** Only the first series, the total: what it's made of is in the page's table. */
    private fun bars(script: String, label: String): Chart? {
        val table = table(script)?.takeIf { it.rows.isNotEmpty() && it.columns.size > 1 } ?: return null
        return Chart(label, table.rows.map { it.getString(0).trim() }, listOf(Series(table.columns[1], table.rows.indices.map { table.number(it, 1) })))
    }

    private fun radar(script: String): Block.Charts? = runCatching {
        val config = JSONObject(CHART_JS.find(script)!!.groupValues[1])
        if (config.getString("type") != "radar") return null
        val data = config.getJSONObject("data")
        val names = data.getJSONArray("labels")
        val sets = data.getJSONArray("datasets")
        val max = config.optJSONObject("options")?.optJSONObject("scale")?.optJSONObject("ticks")?.optDouble("max", 0.0) ?: 0.0
        Block.Charts(listOf(Chart(
            label = "",
            names = (0 until names.length()).map(names::getString),
            series = (0 until sets.length()).map { i ->
                val set = sets.getJSONObject(i)
                val values = set.getJSONArray("data")
                Series(set.optString("label"), (0 until values.length()).map { values.optDouble(it, 0.0).toFloat() }, tone(set.optString("borderColor")))
            },
            isRadar = true,
            max = max.toFloat(),
        )))
    }.getOrNull()

    private fun plain(number: Float) = if (number == number.toInt().toFloat()) number.toInt().toString() else number.toString()

    /** "#92c5de" or "rgba( 43,131,207, 1)", opaque. */
    fun color(css: String?): Int? {
        val hex = css?.let(HEX::find)?.groupValues?.get(1)
        if (hex != null) return 0xFF000000.toInt() or hex.toInt(16)
        val (r, g, b) = css?.let(RGB::find)?.destructured ?: return null
        return 0xFF000000.toInt() or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
    }

    /** What the site means by a color: its greens, yellows, reds and blues change from chart to chart. */
    fun tone(css: String?): Tone {
        val color = color(css) ?: return Tone.NONE
        val r = color shr 16 and 0xFF
        val g = color shr 8 and 0xFF
        val b = color and 0xFF
        val max = maxOf(r, g, b)
        return when {
            max - minOf(r, g, b) < 24 -> Tone.NONE
            max == b -> Tone.INFO
            max == g -> Tone.OK
            g > r * 0.75f -> Tone.WARN
            else -> Tone.WRONG
        }
    }

    private val TYPE = Regex("new google\\.visualization\\.(\\w+Chart)\\(")
    private val COLUMNS = Regex("cols:\\s*(\\[.*?\\])\\s*\\}", RegexOption.DOT_MATCHES_ALL)
    private val ROWS = Regex("addRows\\(\\s*(\\[.*?\\])\\s*\\)", RegexOption.DOT_MATCHES_ALL)
    private val COLORS = Regex("\"colors\":(\\[[^\\]]*\\])")
    private val CHART_JS = Regex("new Chart\\(\\s*'[^']+',\\s*(\\{.*\\})\\s*\\)", RegexOption.DOT_MATCHES_ALL)
    private val HEX = Regex("#([0-9a-fA-F]{6})")
    private val RGB = Regex("rgba?\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)")
}
