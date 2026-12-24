package cl.erz.sailer.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchiveTest {
    private val section = "https://www.u-cursos.cl/x/material_docente/"

    @Test fun findsTheList() {
        val html = """<script> quickAjax( 'compress?id=12', function( t ) {} ); </script>"""
        assertEquals("${section}compress?id=12", Archive.address(html, "${section}detalle?id=12"))
        assertNull(Archive.address("<p>compress?id=12</p>", "${section}detalle?id=12"))
    }

    @Test fun listsFiles() {
        val files = Archive.parse(
            """<table><tr><th>Contenido</th><td><ul>
            <li><a href="${section}bajar?id=12&lsar=1&file=0" class="file png">a/b/lines.PNG</a> <em>59 kb</em></li>
            <li><a href="${section}bajar?id=12&lsar=1&file=1" class="file pdf">Pauta.pdf</a> <em>1 mb</em></li>
            <li><a href="${section}bajar?id=12&lsar=1&file=2">notas.ipynb</a></li>
            <li>vacía/</li></ul></td></tr></table>""", "${section}compress?id=12",
        )
        assertEquals(listOf("lines.PNG", "Pauta.pdf", "notas.ipynb", "vacía"), files.map { it.title })
        assertEquals("59 kb · a/b", files[0].subtitle)
        assertEquals(listOf(true, false, null, null), files.map { it.preview?.isImage })
        assertEquals("${section}bajar?id=12&lsar=1&file=1", files[1].download)
        assertEquals("https://www.u-cursos.cl/d/images/mime/default.svg", files[2].icon)
        assertNull(files[3].download)
    }
}
