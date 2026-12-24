package cl.erz.sailer.page

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningsTest {
    private val forum = "https://www.u-cursos.cl/x/foro/"

    @Test fun openedElsewhereUntilTheListLoadsAgain() {
        val loaded = Openings.count
        Openings.add("$forum?id_tema=4&id_mensaje=12")
        assertTrue(Openings.isAfter("$forum?id_mensaje=12", loaded))
        assertFalse(Openings.isAfter("$forum?id_mensaje=123", loaded))
        assertFalse(Openings.isAfter("$forum?id_mensaje=12", Openings.count))
    }
}
