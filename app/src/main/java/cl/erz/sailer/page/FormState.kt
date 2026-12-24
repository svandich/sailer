package cl.erz.sailer.page

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What has been filled in of a [SiteForm], and what that sends to the site. */
class FormState(val form: SiteForm) {

    private val initial = mutableMapOf<SiteForm.Field, String>()
    private val values = mutableMapOf<SiteForm.Field, String>()
    /** The text of a choice's "Otro...". */
    private val others = mutableMapOf<SiteForm.Field, String>()
    private val recipients = mutableSetOf<SiteForm.Recipient>()
    private val initialRecipients: Set<SiteForm.Recipient>
    /** Blocks opened by hand: "Programar Envío". */
    val openGroups = mutableSetOf<String>()

    init {
        for (field in form.fields) {
            values[field] = when (field) {
                is SiteForm.Hidden -> field.value
                is SiteForm.Text -> field.value
                is SiteForm.Choice -> field.selected.orEmpty()
                is SiteForm.Check -> if (field.isChecked) field.value else ""
                is SiteForm.Date -> field.epochSeconds?.toString().orEmpty()
                is SiteForm.Time -> field.value
                is SiteForm.Recipients -> "".also { recipients += field.options.filter { it.isChecked } }
                else -> ""
            }
        }
        initial += values
        initialRecipients = recipients.toSet()
    }

    val isChanged: Boolean get() = values != initial || others.values.any { it.isNotEmpty() } || recipients != initialRecipients

    operator fun get(field: SiteForm.Field): String = values[field].orEmpty()
    operator fun set(field: SiteForm.Field, value: String) { values[field] = value }

    fun other(field: SiteForm.Choice): String = others[field].orEmpty()
    fun setOther(field: SiteForm.Choice, text: String) { others[field] = text }

    fun isChecked(recipient: SiteForm.Recipient) = recipient in recipients
    fun setChecked(recipient: SiteForm.Recipient, isChecked: Boolean) {
        if (isChecked) recipients += recipient else recipients -= recipient
    }

    fun date(field: SiteForm.Date): LocalDate? =
        this[field].toLongOrNull()?.let { java.time.Instant.ofEpochSecond(it).atZone(ZONE).toLocalDate() }

    /** Sets a date. An interval never ends before it starts: its other end follows. */
    fun setDate(field: SiteForm.Date, date: LocalDate?) {
        this[field] = date?.atStartOfDay(ZONE)?.toEpochSecond()?.toString().orEmpty()
        val (start, end) = interval ?: return
        val from = date(start)
        val to = date(end)
        if (field == start && from != null && (to == null || to < from)) this[end] = this[start]
        if (field == end && to != null && (from == null || to < from)) this[start] = this[end]
    }

    fun time(field: SiteForm.Time): LocalTime? = runCatching { LocalTime.parse(this[field].padStart(5, '0')) }.getOrNull()

    /** Sets a time. An empty or earlier end of the same day moves to a class's length later. */
    fun setTime(field: SiteForm.Time, time: LocalTime) {
        this[field] = format(time)
        val times = form.fields.filterIsInstance<SiteForm.Time>().filter { it.group == null }
        if (times.size != 2 || field != times[0]) return
        val end = time(times[1])
        val isSameDay = interval?.let { (a, b) -> date(a) == date(b) } != false
        if (end == null || (isSameDay && end <= time)) {
            val later = time.plusMinutes(CLASS_MINUTES)
            this[times[1]] = format(if (later > time) later else LocalTime.of(23, 59))
        }
    }

    private fun format(time: LocalTime) = "%02d:%02d".format(java.util.Locale.ROOT, time.hour, time.minute)

    // An event's first and last day.
    private val interval: Pair<SiteForm.Date, SiteForm.Date>? =
        form.fields.filterIsInstance<SiteForm.Date>().filter { it.group == null && !it.name.endsWith("[repetir_hasta]") }
            .takeIf { it.size == 2 }?.let { it[0] to it[1] }

    /** The rules the site's scripts apply to its forms. */
    fun isShown(field: SiteForm.Field): Boolean = when {
        field is SiteForm.Hidden -> false
        field.group != null && field.group !in openGroups -> false
        field is SiteForm.File && field.onlyWith != null ->
            form.fields.firstOrNull { it is SiteForm.Choice && it.name == field.onlyWith.first }?.let { this[it] == field.onlyWith.second } != false
        field is SiteForm.Time -> form.fields.none { it is SiteForm.Check && it.hidesTimes && this[it].isNotEmpty() }
        // Only what starts and ends on the same day can repeat.
        field.name.endsWith("[repetir]") -> interval?.let { (a, b) -> date(a) != null && date(a) == date(b) } != false
        field.name.endsWith("[repetir_hasta]") ->
            form.fields.firstOrNull { it.name.endsWith("[repetir]") }?.let { isShown(it) && this[it].isNotEmpty() } != false
        else -> true
    }

    /** The required fields still empty, for [submit]. */
    fun missing(submit: SiteForm.Submit, hasFiles: (SiteForm.File) -> Boolean): List<SiteForm.Field> = form.fields.filter { field ->
        field.isRequired && isShown(field) && (field.group == null || field.group == submit.group) && when (field) {
            is SiteForm.Recipients -> field.options.none { it in recipients }
            is SiteForm.File -> !hasFiles(field)
            // 0 is the site's "none" too.
            is SiteForm.Choice -> if (this[field] == SiteForm.OTHER && field.otherName != null) other(field).isBlank() else this[field].isEmpty()
            is SiteForm.Info, is SiteForm.Section, is SiteForm.Hidden -> false
            else -> this[field].isBlank()
        }
    }

    /** Everything a browser would send; [files] has what the site answered to each upload. */
    fun encode(submit: SiteForm.Submit, files: Map<SiteForm.File, List<String>> = emptyMap()): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        for (field in form.fields) when (field) {
            is SiteForm.Info, is SiteForm.Section -> Unit
            is SiteForm.Hidden -> result += field.name to field.value
            is SiteForm.Choice -> {
                val value = if (field.name.endsWith("[repetir]") && !isShown(field)) "" else this[field]
                val isOther = value == SiteForm.OTHER && field.otherName != null
                if (isOther) result += field.name to other(field).trim()
                else if (field.options.any { it.value == value }) result += field.name to value
            }
            is SiteForm.Check -> if (this[field].isNotEmpty()) result += field.name to field.value
            is SiteForm.Date -> result += field.name to if (field.group != null && field.group != submit.group) "0" else this[field].ifEmpty { "0" }
            is SiteForm.Recipients -> field.options.filter { it in recipients }.forEach { result += it.name to it.value }
            is SiteForm.File -> {
                result += field.name to ""
                if (isShown(field)) files[field].orEmpty().forEachIndexed { i, answer -> result += field.name.replace("[]", "[$i]") to answer }
            }
            is SiteForm.Text -> result += field.name to if (field.kind == SiteForm.TextKind.PLAIN) this[field].replace("\r\n", "\n").replace("\n", "\r\n") else this[field]
            is SiteForm.Time -> result += field.name to this[field]
        }
        if (submit.name != null) result += submit.name to submit.value
        return result
    }

    companion object {
        /** The site's days are Chile's, wherever the phone is. */
        val ZONE: ZoneId = ZoneId.of("America/Santiago")
        private const val CLASS_MINUTES = 90L

        /** What the site's upload widget puts in the form: the answer, as JavaScript would write it. */
        fun uploadAnswer(json: String): String? = when (val value = runCatching { org.json.JSONTokener(json.trim()).nextValue() }.getOrNull()) {
            is String -> value
            is org.json.JSONArray -> (0 until value.length()).joinToString(",") { value.get(it).toString() }
            is Number -> value.toString()
            else -> null
        }?.takeIf { it.isNotBlank() }
    }
}

/** Raised every time something is saved, so that the screens behind load again. */
object SiteChanges {
    var count = 0
        private set

    fun saved() { count++ }
}
