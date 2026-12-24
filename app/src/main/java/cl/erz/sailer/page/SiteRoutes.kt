package cl.erz.sailer.page

import java.net.URI

/** Which of the site's pages Sailer draws itself, by URL. */
object SiteRoutes {

    // Sections read by PageParser, wherever they hang from: a course, a
    // community, an institution or a person.
    private val SECTIONS = setOf(
        "clases", "correo", "encuestas", "historial", "integrantes", "material_alumnos", "material_docente", "materiales",
        "notas", "actas", "novedades", "datos_curso", "tareas", "foro", "blog", "enlaces", "reservas", "votaciones", "galeria",
        "asistencias2", "afiches", "cursos_departamento", "foro_institucion", "notas_institucion", "novedades_institucion",
        "datos_institucion", "comunidades", "mis_canales", "todos_cursos", "favoritos", "datos_usuario", "mi_blog",
        "correo_usuario", "tareas_usuario", "buscador", "datos_ramo",
        "tests", "coevaluaciones", "rubricas", "servicios_comunidades", "estadisticas_curso",
    )

    // The calendar's own views are CalendarActivity's; these are its other pages.
    private val CALENDARS = setOf("horario", "calendario", "calendario_institucion")
    private val CALENDAR_PAGES = setOf("evento", "detalle", "o")

    // Pages that are applications of their own: answering a survey, taking
    // attendance, tagging and uploading photos, joining a community, taking a test.
    private val WEB_ONLY = Regex("^(encuestas/o/.*|encuestas/responder.*|asistencias2/attendance.*|galeria/(objeto|agregar|editar).*|integrantes/.+|tests/(?!(responder|preguntas_revisar)$).+|coevaluaciones/(?!detalle$).+|rubricas/.+)$")

    // A place's root, which redirects to one of its sections.
    private val ROOT = Regex("^/(usuario/[0-9a-f]{32}|[^/]+/\\d+|[^/]+/\\d{4}/\\d+/[^/]+/\\d+(/grupos/\\d+/\\d+)?|[a-z]+/[A-Z]{2}[A-Z0-9]*)/?$")

    private val DOWNLOAD = Regex("/(bajar|bajar_[a-z]+)$|/r/[^/]+$")

    fun isSite(url: String): Boolean = path(url) != null

    fun isDownload(url: String): Boolean = path(url)?.let(DOWNLOAD::containsMatchIn) == true

    fun isNative(url: String): Boolean {
        val path = path(url) ?: return false
        if (isDownload(url)) return false
        if (ROOT.matches(path)) return true
        val segments = path.trim('/').split('/')
        val at = segments.indexOfLast { it in SECTIONS || it in CALENDARS }
        if (at < 0) return false
        val rest = segments.drop(at + 1)
        if (segments[at] in CALENDARS) return rest.firstOrNull() in CALENDAR_PAGES
        return !WEB_ONLY.matches((listOf(segments[at]) + rest).joinToString("/"))
    }

    /** The path of an https u-cursos.cl URL, null for anything else. */
    private fun path(url: String): String? {
        val bare = url.substringBefore('#').substringBefore('?')
        val uri = runCatching { URI(bare.replace(" ", "%20")) }.getOrNull() ?: return null
        if (uri.scheme != "https" || (uri.host != "www.u-cursos.cl" && uri.host != "u-cursos.cl")) return null
        return uri.path.orEmpty().ifEmpty { "/" }
    }
}
