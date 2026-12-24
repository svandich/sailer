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
}
