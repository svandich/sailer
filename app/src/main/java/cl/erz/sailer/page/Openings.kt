package cl.erz.sailer.page

/**
 * What has been opened, in order. A list on another screen no longer shows as
 * unread what was opened after it loaded; when it loads again, the site decides
 * (there may be new replies).
 */
object Openings {
    private val last = mutableMapOf<String, Int>()
    var count = 0
        private set

    fun add(url: String) { last[key(url)] = ++count }

    /** Whether [url] was opened after the first [seen] openings. */
    fun isAfter(url: String, seen: Int): Boolean = (last[key(url)] ?: 0) > seen

    // The same message has different addresses depending on the list.
    private fun key(url: String): String =
        MESSAGE.find(url)?.let { url.substringBefore('?') + "?" + it.groupValues[1] } ?: url.substringBefore('#')

    private val MESSAGE = Regex("[?&](id_mensaje=\\d+)")
}
