package cl.erz.sailer.site

import org.json.JSONArray
import org.json.JSONObject

/**
 * Where a u-cursos.cl page is: the course, community, institution or person it
 * belongs to ([title], [subtitle]), the sections that place has (the site's
 * `ul.modulos` dropdown) and its own actions (`#menu_curso`: favorite, set as
 * home). The site's versions of these are hidden; the toolbar shows them
 * instead (see [cl.erz.sailer.ui.SectionSelector]).
 */
data class SitePlace(
    val title: String,
    val subtitle: String,
    val sections: List<Section>,
    val actions: List<Action>,
) {
    data class Section(val label: String, val url: String, val icon: String?, val isSelected: Boolean)

    data class Action(val label: String, val url: String)

    companion object {
        /** The key that tells this message apart from SiteMenu's on the same bridge. */
        private const val KEY = "place"

        // `/<institution>/<year>/<semester>/<code>/<section>/`: a course or a community.
        private val COURSE = Regex("^https://(?:www\\.)?u-cursos\\.cl/[^/]+/\\d{4}/\\d+/[^/]+/\\d+/")
        private val HISTORY_PATH = Regex("/historial/?$")
        private val ICON_NAME = Regex("(/servicios/)[a-z0-9_]+?(_v\\d+\\.svg)$")

        /** Null if [json] is some other message. */
        fun parse(json: String, historyLabel: String): SitePlace? = runCatching {
            val o = JSONObject(json).optJSONObject(KEY) ?: return null
            val sections = o.getJSONArray("sections").objects().map {
                Section(it.getString("label"), it.getString("url"), it.optString("icon").ifEmpty { null }, it.optBoolean("sel"))
            }
            SitePlace(
                title = o.getString("title"),
                subtitle = o.optString("subtitle"),
                sections = withHistory(sections, historyLabel),
                actions = o.getJSONArray("actions").objects().map { Action(it.getString("label"), it.getString("url")) },
            )
        }.getOrNull()

        /**
         * Every course and community has a Historial, but the site only lists
         * it while it's open. Adds it in its alphabetical place.
         */
        fun withHistory(sections: List<Section>, label: String): List<Section> {
            if (sections.any { HISTORY_PATH.containsMatchIn(it.url) }) return sections
            val base = sections.firstNotNullOfOrNull { COURSE.find(it.url)?.value } ?: return sections
            val icon = sections.firstNotNullOfOrNull { it.icon?.takeIf(ICON_NAME::containsMatchIn) }
                ?.let { ICON_NAME.replace(it, "$1historial$2") }
            val history = Section(label, "${base}historial/", icon, isSelected = false)
            val index = sections.indexOfFirst { it.label.compareTo(label, ignoreCase = true) > 0 }.let { if (it < 0) sections.size else it }
            return sections.toMutableList().apply { add(index, history) }
        }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

        /** Hides what [EXTRACT_JS] reads, as part of MainActivity's own style. */
        const val HIDDEN_SELECTORS = "#navigation-wrapper > .curso, ul.modulos, #navbar, h1.modulo"

        /** Posts the place through `sailerBridge`, like SiteMenu.EXTRACT_JS. */
        const val EXTRACT_JS = """
            (function() {
                if (!window.sailerBridge) return;
                function text(el) { return el ? el.textContent.replace(/\s+/g, ' ').replace(/^ | ${'$'}/g, '') : ''; }
                var head = document.querySelector('#navigation-wrapper > .curso h1'), title = '';
                if (head) {
                    head = head.cloneNode(true);
                    [].forEach.call(head.querySelectorAll('ul, a.menu_curso'), function(e) { e.remove(); });
                    title = text(head);
                }
                sailerBridge.postMessage(JSON.stringify({ place: {
                    title: title || document.title.split(' :: ')[0],
                    subtitle: text(document.querySelector('#navigation-wrapper > .curso h2')),
                    sections: [].map.call(document.querySelectorAll('ul.modulos > li > a'), function(a) {
                        var img = a.querySelector('img');
                        return { label: text(a), url: a.href, icon: img ? img.src : '', sel: a.parentNode.classList.contains('sel') };
                    }),
                    actions: [].map.call(document.querySelectorAll('#menu_curso a'), function(a) { return { label: text(a), url: a.href }; })
                } }));
            })();
        """
    }
}
