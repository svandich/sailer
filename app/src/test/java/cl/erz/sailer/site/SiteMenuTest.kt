package cl.erz.sailer.site

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SiteMenuTest {

    @Test fun scheduleHangsFromTheProfile() {
        fun schedule(href: String) = SiteMenu.User("Ana", href, null).schedule
        assertEquals("https://www.u-cursos.cl/usuario/0a1b/horario/", schedule("https://www.u-cursos.cl/usuario/0a1b/datos_usuario/"))
        assertEquals("https://www.u-cursos.cl/usuario/0a1b/horario/", schedule("https://www.u-cursos.cl/usuario/0a1b/"))
        assertNull(schedule("https://www.u-cursos.cl/"))
    }

    @Test fun readsBubblesNewsAndGroups() {
        val menu = SiteMenu.parse(
            """{"actions":[],"sections":[{"id":"cursos","title":"Primavera 2026","rows":[
                {"label":"Sistemas Digitales","sub":"EL3102-1","badge":"2","open":true,"news":[{"label":"Foro","badge":"2"}],
                 "groups":[{"label":"Grupo 8","sub":"Control 2"}]}]},
                {"id":"instituciones","title":"Instituciones","rows":[{"label":"Universidad de Chile","badge":"+99","open":false}]}]}"""
        )!!
        val course = menu.sections[0].rows.single()
        assertEquals("2", course.badge)
        assertEquals(listOf("Foro" to "2"), course.news.map { it.label to it.badge })
        assertEquals(listOf("Grupo 8" to "Control 2"), course.groups.map { it.label to it.sub })

        val toggled = menu.toggleNews("cursos")
        assertEquals(false, toggled.sections[0].rows.single().isOpen)
        assertEquals(menu.sections[1], toggled.sections[1])
    }

    /** What the last version cached, before there were bubbles. */
    @Test fun readsAMenuWithoutBubbles() {
        val row = SiteMenu.parse("""{"actions":[],"sections":[{"title":"Comunidades","rows":[{"label":"Audio FCFM"}]}]}""")!!.sections[0].rows[0]
        assertEquals("", row.badge)
        assertEquals(emptyList<SiteMenu.Row>(), row.news + row.groups)
    }
}
