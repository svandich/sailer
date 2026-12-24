package cl.erz.sailer.page

import cl.erz.sailer.site.SitePlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

/** The markup is the site's; the people, courses and texts are made up. */
class PageParserTest {

    private val course = "https://www.u-cursos.cl/ingenieria/2026/1/XX1001/1/"

    private fun page(body: String, path: String = "foro/", module: String = "foro", around: String = "") = PageParser.parse(
        """<html><head><title>XX1001-1 Curso :: Foro</title></head><body class="logeado"><div id="navigation-wrapper">$around
           <div id="body" class="ucursos $module focus-dark">$body</div></div></body></html>""", course + path,
    )

    private fun time(short: String, long: String) =
        """<span class="tiempo_rel" data-time="1"><span class="no-excel only-movil">$short</span><span class="no-excel no-movil">$long</span><span class="only-excel">2026-01-01 10:00:00</span></span>"""

    @Test fun loggedOutPageIsRejected() {
        assertThrows(PageParser.LoggedOutException::class.java) { PageParser.parse("<body class='deslogeado'></body>", course) }
    }

    @Test fun placeTabsActionsAndNextPage() {
        val p = page(
            """<ul class="modulo"><li class="sel"><a href=".">Todos</a></li><li><a href="mis_mensajes">Mis Mensajes</a></li></ul>
               <a class="boton primary" href="mensaje?id_tema=">Agregar</a> <a class="boton" href="javascript:x()">No</a>
               <a class="boton confirm borrar" href="evento?accion=borrar&id=">Borrar</a>
               <ul class="paginas"><li class="siguiente"><a href="?offset=1">»</a></li></ul>""",
            around = """<div class="curso"><h1>Curso <a class="menu_curso">x</a><ul id="menu_curso"><li><a href="?fav=1">Favorito</a></li></ul></h1><h2>XX1001-1</h2></div>
               <ul class="modulos"><li class="sel"><a href="${course}foro/"><img src="https://static.u-cursos.cl/images/servicios/foro_v1.svg"><span>Foro</span></a></li>
               <li><a href="${course}integrantes/">Integrantes</a></li></ul>""",
        )
        assertEquals("foro", p.module)
        assertEquals("Curso", p.place.title)
        assertEquals(listOf("Favorito"), p.place.actions.map { it.label })
        assertEquals(listOf("Todos", "Mis Mensajes"), p.tabs.map { it.label })
        assertEquals(listOf(Link("Agregar", "${course}foro/mensaje?id_tema=")), p.actions)
        assertEquals("${course}foro/?offset=1", p.next)

        val sections = SitePlace.withHistory(p.place.sections, "Historial")
        assertEquals(listOf("Foro", "Historial", "Integrantes"), sections.map { it.label })
        assertEquals("${course}historial/", sections[1].url)
        assertEquals("https://static.u-cursos.cl/images/servicios/historial_v1.svg", sections[1].icon)
        assertEquals(sections, SitePlace.withHistory(sections, "Historial"))
    }

    @Test fun gradesInTheHistoryLeadToTheirRow() {
        fun row(service: String, title: String) = """<li class="objetoflex"><div class="cargo"><img src="https://static.u-cursos.cl/images/servicios/${service}_v1.svg" class="icono"></div>
            <div><h1>$title <em>${time("9 Dic", "9 de Diciembre")}</em></h1><h2><a class="usuario" href="/usuario/a/">Ana</a></h2></div></li>"""
        val rows = page("<ul>${row("notas", "C1+C2 (50%)")}${row("notas", "Nota Final")}${row("foro", "Hola")}</ul>", "historial/", "historial").blocks.map { it as Block.Item }
        assertNull(rows[2].url)
        assertTrue(SiteRoutes.isNative(rows[0].url!!))
        assertTrue(rows[0].url!!.startsWith("${course}notas/#"))

        fun grade(id: Int, title: String) = """<tr><td><h1>$title <a class="opcion stats" href="?id_evaluacion=$id&escala=0"><span class="tooltip">Estadísticas</span></a></h1></td><td><h1 class="strong">5.0</h1></td></tr>"""
        val head = "<table><thead><tr><th>Evaluación</th><th>Prom.</th></tr></thead><tbody>"
        val grades = page("$head${grade(1, "C1+C2 (50%)")}${grade(2, "Nota final")}${grade(3, "Nota Final")}</tbody></table>", "notas/alumno", "notas")
        assertEquals("${course}notas/alumno?id_evaluacion=1&escala=0", Grades.find(rows[0].url!!, grades)?.url)
        assertEquals("${course}notas/alumno?id_evaluacion=3&escala=0", Grades.find(rows[1].url!!, grades)?.url)
        assertNull(Grades.find(rows[1].url!!, page("$head${grade(1, "Examen")}</tbody></table>", "notas/alumno", "notas")))
        assertNull(Grades.find("${course}notas/", grades))
    }

    @Test fun materialRow() {
        val p = page(
            """<form action="bajar" id="form"><table><thead><tr><th class="nodownload"><input type="checkbox"></th><th>Nº</th><th class="responsive-main">Título</th><th>Por</th></tr></thead>
               <tbody><tr class="separador"><td></td><td colspan="3">Guías</td></tr><tr class="nuevo"><td><input type="checkbox"></td><td>1</td>
               <td><h1><a href="detalle?id=7"><img class="icono" src="/d/pdf.svg"> Guía 1.pdf</a>
               <a class="star on" href="javascript:quickAjax( '?accion=star&id=7',function(){});">s</a> <a class="download hover" href="bajar?id=7">D</a></h1><h2>1.4 mb</h2></td>
               <td><div class="objetoflex"><img class="avatar" alt="Ana P." src="/a.svg"><h1><a class="usuario" href="/usuario/1/">Ana Pérez</a></h1><h2>${time("2 Sep", "2 de Septiembre")}</h2></div></td></tr></tbody></table></form>""",
            "material_docente/", "material_docente",
        )
        assertEquals(Block.Heading("Guías"), p.blocks[0])
        val item = p.blocks[1] as Block.Item
        assertEquals("Guía 1.pdf", item.title)
        assertEquals("1.4 mb", item.subtitle)
        assertEquals("${course}material_docente/detalle?id=7", item.url)
        assertEquals("${course}material_docente/bajar?id=7", item.download)
        assertEquals("Ana Pérez", item.person?.name)
        assertEquals("2 Sep", item.date)
        assertEquals(Star(true, "${course}material_docente/?accion=star&id=7"), item.star)
        assertTrue(item.isUnread)
    }

    @Test fun gradeRow() {
        val p = page(
            """<table><thead><tr><th>Evaluación</th><th>P1</th><th>P2</th><th>Prom.</th></tr></thead><tbody><tr>
               <td><h1>Control 1</h1><h2>${time("9 Sep", "9 de Septiembre")}</h2></td><td><h1><span class="wrong">3.0</span></h1><h2>1/2</h2></td>
               <td><h1><span class=""></span></h1></td><td><h1 class="strong"><span class="">5.5</span></h1></td></tr></tbody></table>""", "notas/alumno", "notas",
        )
        val item = p.blocks.single() as Block.Item
        assertEquals("Control 1", item.title)
        assertEquals("9 Sep", item.subtitle)
        assertEquals(Cell("Prom.", "5.5"), item.value)
        assertEquals(listOf(Cell("P1", "3.0 · 1/2", Tone.WRONG)), item.cells)
    }

    @Test fun detailsKeepTheHour() {
        val p = page("""<table class="detalle"><tbody><tr><th>Hasta</th><td>${time("25 Nov", "25 de Noviembre a las 23:59 hrs.")}</td></tr></tbody></table>""", "tareas/detalle", "tareas")
        val field = p.blocks.single() as Block.Field
        assertTrue(field.html, "23:59" in field.html)
        assertFalse("25 Nov<" in field.html)
    }

    private val thread = """<div id="raiz_10" class="new"><div class="sticky"><div class="cargo cargo-profesor_auxiliar"><img class="avatar" alt="A" src="/a.svg"></div><h1><a id="mensaje-titulo" href="javascript:t()">Hola</a><em>2</em></h1>
        <h2><a class="usuario" href="/usuario/1/">Ana</a> <em>${time("1 Dic", "1 de Diciembre")}</em></h2></div>
        <div id="mensaje_10" class="msg raiz"><div class="texto"><span class="ta">Texto <b>uno</b></span><ul class="opciones"><li><a href="javascript:responder( 10 )">R</a></li><li><a class="permalink" href="${course}foro/o/10">P</a></li></ul></div>
        <div id="mensaje_11" class="msg hijo"><span class="autor"><img class="cargo" title="Estudiante" src="https://static.u-cursos.cl/images/cargos/alumno.svg"> <a class="usuario" href="/usuario/2/">Beto</a></span><div class="texto"><span class="ta">Dos</span><ul class="menu"><li><a href="#mensaje_10">Padre</a></li></ul></div></div>
        <div id="mensaje_12" class="msg hijo"><span class="autor"><a class="usuario" href="/usuario/1/">Ana</a></span><div class="texto"><span class="ta">Tres</span><ul class="menu"><li><a href="#mensaje_11">Padre</a></li></ul></div></div></div></div>"""

    @Test fun forumListsConversations() {
        val item = page(thread).blocks.single() as Block.Item
        assertEquals("Hola", item.title)
        assertEquals("${course}foro/o/10", item.url)
        assertEquals("Texto uno", item.subtitle)
        assertTrue(item.isUnread)
    }

    @Test fun forumConversationIsATree() {
        val posts = page(thread, "foro/?offset=0&id_mensaje=11").blocks.map { it as Block.Post }
        assertEquals(listOf(0, 1, 2), posts.map { it.depth })
        assertEquals(listOf("Ana", "Beto", "Ana"), posts.map { it.person?.name })
        assertEquals(listOf("", "", "Beto"), posts.map { it.answers })
        assertEquals(listOf(false, false, true), posts.map { it.isByStarter })
        assertTrue(posts[0].canReply)
        assertTrue(page(thread, "foro/?offset=0&id_mensaje=99").blocks.isEmpty())
    }

    @Test fun openConversationComesAlone() {
        val around = """<ul class="modulo"><li class="sel"><a href="${course}foro/">Todos</a></li><li><a href="${course}foro/mis">Mis</a></li></ul><a class="boton" href="${course}foro/mensaje?id_tema=">Agregar</a>"""
        val pages = """<ul class="paginas"><li class="siguiente"><a href="${course}foro/?offset=1">Siguiente</a></li></ul>"""
        val other = thread.replace("raiz_10", "raiz_20").replace("mensaje_1", "mensaje_2")
        val open = page(around + other + thread + pages, "foro/?offset=0&id_mensaje=11")
        assertEquals(listOf("10", "11", "12"), open.blocks.map { (it as Block.Post).id })
        assertEquals(null, open.next)
        assertTrue(open.tabs.isEmpty() && open.actions.isEmpty())
        val list = page(around + other + thread + pages)
        assertEquals("${course}foro/?offset=1", list.next)
        assertEquals(2, list.blocks.size)
    }

    @Test fun threadLinesGoOnWhileThereAreRepliesToCome() {
        // 0 root; 1 a; 2 a1; 3 a1x; 2 a2; 1 b
        val depths = listOf(0, 1, 2, 3, 2, 1)
        assertEquals(listOf(emptySet(), setOf(1), setOf(1, 2), setOf(1, 2), setOf(1), emptySet()), Thread.openLevels(depths).map { it - 0 })
        assertEquals(listOf(5, 3, 1, 0, 0, 0), depths.indices.map { Thread.replies(depths, it) })
    }

    @Test fun forumShowsWhatPeopleAreInTheCourse() {
        val icons = "https://static.u-cursos.cl/images/cargos"
        val auxiliar = Role("Profesor auxiliar", "$icons/profesor_auxiliar.svg")
        assertEquals(auxiliar, (page(thread).blocks.single() as Block.Item).person?.role)
        val posts = page(thread, "foro/?offset=0&id_mensaje=11").blocks.map { it as Block.Post }
        assertEquals(listOf(auxiliar, Role("Estudiante", "$icons/alumno.svg"), null), posts.map { it.person?.role })
    }

    @Test fun formulasKeepTheirAddress() {
        val html = PageParser.richHtml(org.jsoup.Jsoup.parseBodyFragment(
            """<p><img class="latex" src="?_textarea=latex&amp;md5=ab.svg" alt="x^2" data-src="JTVD"> <img src="/blank.gif" data-src="/r/foto.jpg"></p>""", "${course}foro/").body())
        val images = org.jsoup.Jsoup.parse(html).select("img").map { it.attr("src") }
        assertEquals(listOf("${course}foro/?_textarea=latex&md5=ab.svg", "https://www.u-cursos.cl/r/foto.jpg"), images)
        assertEquals(listOf(true, false), images.map(Formula::isFormula))
    }

    @Test fun formulasTakeTheTextColor() {
        val svg = "<svg width='1pt'><g fill='#fff'/><rect fill='#000000' stroke=\"#FFF\"/><g fill='#ff0000'/><g fill='#fff000'/></svg>"
        assertEquals("<svg fill='#123456' width='1pt'><g fill='#123456'/><rect fill='#123456' stroke='#123456'/><g fill='#ff0000'/><g fill='#fff000'/></svg>", Formula.recolor(svg, "#123456"))
    }

    @Test fun initialsAreNotAPhoto() {
        val photo = "https://static.u-cursos.cl/r/usuario/1/datos_usuario/av_1.jpg"
        assertEquals(photo, Person("Ana", photo, null).photo)
        assertNull(Person("Ana", "https://static.u-cursos.cl/images/siglas/A.svg", null).photo)
        assertNull(Person("Ana", null, null).photo)
    }

    @Test fun officialPhotosHaveALargerVersion() {
        fun large(avatar: String) = Person("Ana", avatar, null).largePhoto
        assertEquals("https://ucampus.uchile.cl/d/r/usuario/1/perfil/ab_200.jpg", large("https://ucampus.uchile.cl/d/r/usuario/1/perfil/ab.jpg"))
        assertNull(large("https://ucampus.uchile.cl/d/r/usuario/1/perfil/ab_200.jpg"))
        assertNull(large("https://static.u-cursos.cl/r/usuario/1/datos_usuario/av_1.jpg"))
    }

    @Test fun profileFormKeepsItsExplanations() {
        val html = """<form method="post" action="?"><table><tbody>
            <tr class="separador"><td>Información Privada <em>sólo visible por profesores</em></td></tr>
            <tr><th>Foto Oficial</th><td id="foto"><img class="photo foto" src="/f.jpg"><p>Cámbiala</p></td></tr>
            <tr><th>Datos</th><td><a class="boton" href="https://a.cl/">Uno</a> <a class="boton" href="https://b.cl/">Dos</a></td></tr>
            <tr><th>Avatar</th><td><div id="avatar"><img class="avatar" src="/a.jpg"></div><span class="ayuda">Sin ofender.</span><ul>
            <li><label><input type="radio" name="tipo" value="ninguno" onclick="${'$'}('#avatar').html( '&lt;img src=\'https://www.u-cursos.cl/DR.svg\' /&gt;' )">Ninguno</label></li>
            <li><label><input type="radio" name="tipo" value="foto" onclick="${'$'}('#avatar').html( ${'$'}('#foto').html() )" checked>Usar mi foto</label></li>
            <li><label><input type="radio" name="tipo" value="otro">Personalizado...</label><div style="display: none"><input type="hidden" name="avatar[]" class="_upload"></div></li></ul></td></tr>
            <tr><th>Orden</th><td><label><h1><input type="radio" name="listas" value="a" checked> Apellidos</h1><h2>Social</h2></label></td></tr>
            </tbody></table><input type="submit" value="Guardar"></form>"""
        val form = (page(html, "datos_usuario/editar", "datos_usuario").blocks.single() as Block.Form).form
        assertEquals(SiteForm.Section("Información Privada", note = "Sólo visible por profesores"), form.fields[0])
        assertEquals("https://www.u-cursos.cl/f.jpg", (form.fields[1] as SiteForm.Info).image)
        assertEquals(listOf(Link("Uno", "https://a.cl/"), Link("Dos", "https://b.cl/")), (form.fields[2] as SiteForm.Info).links)
        val avatar = form.fields[3] as SiteForm.Choice
        assertEquals("Sin ofender.", avatar.note)
        assertEquals(listOf("https://www.u-cursos.cl/DR.svg", "https://www.u-cursos.cl/f.jpg", null), avatar.options.map { it.image })
        val file = form.fields[4] as SiteForm.File
        val state = FormState(form)
        assertFalse(state.isShown(file))
        assertEquals(listOf("" to "avatar[]"), state.encode(form.submits.single(), mapOf(file to listOf("x"))).filter { "avatar" in it.first }.map { it.second to it.first })
        state[avatar] = "otro"
        assertTrue(state.isShown(file))
        assertEquals(SiteForm.Option("a", "Apellidos", "Social"), (form.fields[5] as SiteForm.Choice).options.single())
    }

    @Test fun courseFieldsTellTheSemester() {
        fun from(path: String) = (page("""<table class="detalle"><tbody><tr><th>Enviado desde</th><td>
            <h1><a href="https://www.u-cursos.cl/$path">Nombre</a></h1><h2>XX1001-1</h2></td></tr></tbody></table>""", "correo/o/1", "correo")
            .blocks.single() as Block.Field).html
        assertTrue(from("ingenieria/2026/1/XX1001/1/").contains("XX1001-1 · Otoño 2026"))
        assertTrue(from("ingenieria/2025/2/XX1001/1/").contains("XX1001-1 · Primavera 2025"))
        assertTrue(from("ingenieria/2026/3/XX1001/1/").contains("XX1001-1 · Verano 2026"))
        assertFalse(from("uchile/2022/0/COMXX/1/").contains("·"))
    }

    @Test fun fieldsListPeople() {
        val icon = "https://static.u-cursos.cl/images/cargos/alumno.svg"
        val field = page("""<table class="detalle"><tbody><tr><th>Participantes</th><td id="destinatarios"><ul>
            <li class="objetoflex"><div class="cargo cargo-alumno"><img alt="Ana" class="logo avatar chica" src="/a.jpg"></div><div><h1>Ana </h1></div></li>
            <li><a href="javascript:$('#destinatarios').html( quickAjax( '?id=1&amp;accion=destinatarios' ) );void(0);">y 82 más...</a></li><li></li></ul></td></tr></tbody></table>""",
            "correo/detalle?id=1", "correo").blocks.single() as Block.Field
        assertEquals("", field.html)
        assertEquals(listOf(Person("Ana", "https://www.u-cursos.cl/a.jpg", null, Role("Alumno", icon))), field.people)
        assertEquals(Link("y 82 más...", "${course}correo/detalle?id=1&accion=destinatarios"), field.more)

        val all = PageParser.people("""<ul class="list-unstyled multi"><li><h1><img alt="Ana" class="logo avatar chica" src="/a.jpg" /> Ana </h1><h2><img src="$icon" title="Estudiante" class="cargo" /> </h2></li>
            <li><h1><img alt="Beto" class="logo avatar chica" src="/b.jpg" /> Beto </h1><h2></h2></li></ul>""", field.more!!.url)
        assertEquals(listOf(Person("Ana", "https://www.u-cursos.cl/a.jpg", null, Role("Estudiante", icon)), Person("Beto", "https://www.u-cursos.cl/b.jpg", null)), all)
    }

    @Test fun mailsTellWhoReadThem() {
        val mail = """<div class="msg" id="7"><div class="autor"><h1>Ana</h1></div><div class="texto"><span class="ta">Hola</span></div>
            <div class="lect"><a class="lecturas" href="javascript:lecturas( 7 );void(0)">74</a><div class="lista" id="l7"></div></div></div>"""
        val script = """<script>function lecturas( id ) { o.html( '' );
            quickAjax( '${course}correo/detalle?accion=lecturas&id=1&id_mensaje='+id, function( txt ) { o.html( txt ); } ); }</script>"""
        fun pill(body: String) = (page(body, "correo/detalle?id=1", "correo").blocks.single() as Block.Post).pills.single()
        assertEquals(Pill("👁 74", people = "${course}correo/detalle?accion=lecturas&id=1&id_mensaje=7"), pill(mail + script))
        assertEquals(Pill("👁 74"), pill(mail))
    }

    @Test fun attendanceIsAChart() {
        val p = page("""<table class="form"><tbody>
            <tr><th class="">Sin Información</th><td><span class=""><h1>0</h1></span></td><td width="50%" rowspan="3"><div class="viz viz-google chart"></div><script>templatelib.chart()</script></td></tr>
            <tr><th class="ok">Asistida</th><td><span class="ok"><h1>6</h1><h2>75%</h2></span></td></tr>
            <tr><th class="wrong">Inasistencia</th><td><span class="wrong"><h1>2</h1><h2>25%</h2></span></td></tr>
            <tr><th>Total Clases</th><td colspan="2">8</td></tr>
            <tr class="foot"><th>Asistencia</th><td colspan="2"><h1>75%</h1><h2>( Asistidas ) / ( Todas )</h2></td></tr></tbody></table>
            <h1>Detalle <em>8</em></h1><table><thead><tr><th class="number">Nº</th><th class="tipo group">Tipo</th><th class="string">Título</th><th class="number">Estado</th></tr></thead>
            <tbody><tr><td>1</td><td></td><td><h1>Lab</h1><h2>11 Nov</h2></td><td class="wrong"><h1>Inasistencia</h1></td></tr></tbody></table>""", "asistencias2/historial", "asistencias2")
        assertEquals(Block.Shares(
            "Asistencia", "75%",
            listOf(Share("Sin Información", 0f, "0", Tone.NONE), Share("Asistida", 6f, "6", Tone.OK), Share("Inasistencia", 2f, "2", Tone.WRONG)),
            listOf(Cell("Total Clases", "8")), listOf("(Asistidas) / (Todas)"),
        ), p.blocks[0])
        assertEquals(Block.Heading("Detalle (8)"), p.blocks[1])
        val item = p.blocks[2] as Block.Item
        assertEquals("Lab" to "11 Nov", item.title to item.subtitle)
        assertEquals(Cell("Estado", "Inasistencia", Tone.WRONG), item.value)
    }

    @Test fun commentsAreMessages() {
        fun blocks(comments: String) = page("""<table class="form"><tbody><tr><th>Última Modificación</th><td>${time("2 Dic 2022", "02/12/22 a las 20:21 hrs.")}</td></tr>
            <tr><th>Comentarios</th><td><script>coms.init( '1' );</script><ul id="comentarios"><li id="com"><textarea id="comentario"></textarea><iframe name="if"></iframe></li>
            $comments</ul></td></tr></tbody></table>""", "mi_blog/detalle?id=1", "mi_blog").blocks
        val shown = blocks("""<li id="com7"><h1><img alt="Ana" class="logo avatar chica" src="/a.jpg"> <a class="usuario" href="/usuario/1/">Ana</a></h1>
            <h2>${time("3 Jul 2021", "03/07/21 a las 00:12 hrs.")}</h2><p class="texto"><span class="ta">Yo <b>sí</b> :D</span></p></li>""")
        assertEquals("02/12/22 a las 20:21 hrs.", org.jsoup.Jsoup.parse((shown[0] as Block.Field).html).text())
        assertEquals(Block.Heading("Comentarios (1)"), shown[1])
        assertEquals(Block.Post("com7", "", null, Person("Ana", "https://www.u-cursos.cl/a.jpg", "https://www.u-cursos.cl/usuario/1/"), "3 Jul 2021", "Yo <b>sí</b> :D"), shown[2])
        assertEquals(3, shown.size)
        assertEquals(1, blocks("").size)
    }

    @Test fun pdfsHaveAPreview() {
        fun blocks(data: String) = page("""<div class="objeto"><h1>Tarea 1.pdf</h1></div><div class="streaming no-movil"><div>
            <object type="application/pdf" data="$data"></object></div></div>
            <table class="form"><tbody><tr><th>Autor</th><td>Ana</td></tr></tbody></table>""", "material_docente/detalle?id=1", "material_docente").blocks
        val shown = blocks("bajar?id=1")
        assertEquals(Block.Preview("${course}material_docente/bajar?id=1", "Tarea 1.pdf"), shown[1])
        assertEquals("Autor", (shown[2] as Block.Field).label)
        assertTrue(blocks("https://otro.cl/a.pdf").none { it is Block.Preview })
    }

    @Test fun compressedFilesSayWhereTheirContentsAre() {
        val zip = page("""<div class="objeto"><h1>a.zip</h1></div><span id="compress" class="espera">Cargando contenidos...</span>
            <script> quickAjax( 'compress?id=1', function( t ) {} ); </script>""", "material_docente/detalle?id=1", "material_docente")
        assertEquals("${course}material_docente/compress?id=1", zip.contents)
        assertTrue(zip.blocks.none { it is Block.Text })
    }

    @Test fun frontPageNewsAreCompleted() {
        val news = "https://www.u-cursos.cl/ingenieria/2/novedades_institucion/"
        val front = page("""<h2>Noticias</h2><ul><li><a href="${news}o/7">Uno</a></li><li><a href="${news}o/8">Dos</a></li></ul>""", "datos_institucion/", "datos_institucion")
        assertEquals(news, News.section(front))
        assertTrue(News.isIncomplete(front.blocks))
        val post = Block.Post("7", "Uno", "x", Person("Ana", null, null), "7h", "<p>Hola <b>a todos</b></p>", pills = listOf(Pill("Deportes")))
        val (heading, one, two) = News.complete(front.blocks, listOf(post))
        assertEquals(Block.Heading("Noticias"), heading)
        assertEquals(Block.Item("Uno", "${news}o/7", "Hola a todos", post.person, "7h", pills = post.pills), one)
        assertEquals(front.blocks[2], two)
        assertNull(News.section(page("""<ul><li><a href="${news}o/7">Uno</a></li></ul>""")))
    }

    @Test fun pagesAreReadAsWindows1252() {
        assertEquals("Auxiliares – Escuela", byteArrayOf(0x96.toByte()).toString(SiteEncoding.charsetOf("text/html; charset=iso-8859-1")).let { "Auxiliares $it Escuela" })
        assertEquals(Charsets.UTF_8, SiteEncoding.charsetOf("application/json; charset=UTF-8"))
        assertEquals(Charsets.UTF_8, SiteEncoding.charsetOf(null))
    }

    @Test fun eventFormHasDatesAndTimes() {
        val p = page(
            """<form method="post"><input type="hidden" name="csrf" value="c"><table class="form"><tbody><tr class="req"><th>Título</th><td><input type="text" name="evento[titulo]" maxlength="80"></td></tr>
               <tr class="req"><th>Intervalo</th><td><span class="calendario"><input type="hidden" name="evento[fecha_ini]" value="0"><input type="text" class="date"></span>
               <span class="hora"><input class="hora" type="text" name="evento[hora_ini]" value="" inputmode="numeric"></span> hasta <span class="calendario"><input type="hidden" name="evento[fecha_fin]" value="1700000000"><input type="text" class="date"></span>
               <div class="no-req"><label><input type="checkbox" name="evento[todo_dia]" value="1" onclick="$('.hora').toggle()">Todo el día</label></div></td></tr>
               <tr><th>Tipo</th><td><select name="evento[tipo]"><option value="">-</option><option value="+">Otro...</option></select><input class="html_select_otro" name="tmp_evento[tipo]" rel="evento[tipo]"></td></tr>
               <tr><th>Descripción</th><td><textarea class="tinymce" name="desc"></textarea></td></tr></tbody></table><input type="submit" value="Guardar"></form>""",
            "calendario/evento", "calendario",
        )
        val form = (p.blocks.single() as Block.Form).form
        assertEquals("${course}calendario/evento", form.action)
        assertEquals(listOf(SiteForm.Submit("Guardar", null, "Guardar")), form.submits)
        val (hidden, shown) = form.fields.partition { it is SiteForm.Hidden }
        assertEquals(listOf("csrf"), hidden.map { it.name })
        assertEquals(
            listOf("evento[titulo]", "evento[fecha_ini]", "evento[hora_ini]", "evento[fecha_fin]", "evento[todo_dia]", "evento[tipo]", "desc"), shown.map { it.name },
        )
        assertNull((shown[1] as SiteForm.Date).epochSeconds)
        assertEquals(1700000000L, (shown[3] as SiteForm.Date).epochSeconds)
        assertEquals("Desde", shown[1].label)
        assertEquals("Hasta", shown[3].label)
        assertTrue((shown[4] as SiteForm.Check).hidesTimes)
        assertEquals("tmp_evento[tipo]", (shown[5] as SiteForm.Choice).otherName)
        assertEquals(SiteForm.TextKind.RICH, (shown[6] as SiteForm.Text).kind)
    }

    @Test fun itemsOwnTabsAndDelete() {
        val p = page("""<ul class="modulo"><li><a href="semana">Semana</a></li><li><a href="mes">Mes</a></li></ul>
            <ul class="submodulo"><li><a href="detalle?id=1">Detalle</a></li><li class="sel"><a href="evento?id=1">Editar</a></li></ul>
            <form method="post"><table class="form"><tbody><tr><th>Título</th><td><input type="text" name="t"></td></tr></tbody></table>
            <input type="submit" value="Guardar"><a class="boton confirm borrar" href="evento?accion=borrar&id=1">Borrar</a></form>""", "horario/evento?id=1", "horario")
        assertEquals(listOf("Detalle", "Editar"), p.tabs.map { it.label })
        assertEquals(listOf(Link("Borrar", "${course}horario/evento?accion=borrar&id=1", needsConfirmation = true)), p.actions)
    }

    @Test fun filtersKeepTheFormsOtherFields() {
        val p = page("""<form class="filtros"><input type="hidden" name="a" value="ñ"><select name="escala" onchange="this.form.submit()"><option value="">Sin</option><option value="4" selected>0% - 100%</option></select></form>""", "notas/alumno?x=1", "notas")
        val filter = p.blocks.single() as Block.Filter
        assertEquals("${course}notas/alumno?a=%F1&escala=4", filter.options[1].url)
        assertTrue(filter.options[1].isSelected)
    }

    @Test fun switchesOnlyInChannels() {
        val table = """<table><thead><tr><th>Canales</th><th>Push</th></tr></thead><tbody><tr><td><h1>Foro</h1></td><td><a class="status_on" href="javascript:sendStatus('?accion=x', 'i', '')">on</a></td></tr></tbody></table>"""
        assertEquals(Block.Switches("Foro", listOf(Switch("Push", true, "${course}mis_canales/configurar?accion=x"))), page(table, "mis_canales/configurar", "mis_canales").blocks.single())
        // Elsewhere they publish or hide things for everyone: left to the site.
        assertTrue(page(table, "votaciones/", "votaciones").blocks.none { it is Block.Switches })
    }

    @Test fun textOutsideTheSitesCharsetIsSentAsEntities() {
        assertEquals("a%F1o+%26%23128512%3B", SiteEncoding.encode("año 😀"))
    }

    @Test fun profileAndSessions() {
        val profile = page("""<table class="detalle"><tbody><tr><th class="avatar"><img alt="Ana Pérez" src="/a.jpg"></th></tr><tr><th>Cumpleaños</th><td>Hoy</td></tr></tbody></table>""", "x", "datos_usuario")
        val card = profile.blocks.single() as Block.Profile
        assertEquals("Ana Pérez", card.person.name)
        assertEquals("Cumpleaños", card.fields.single().label)

        val sessions = page("""<table><thead><tr><th class="responsive-main">Dispositivo</th><th class="opciones"></th></tr></thead><tbody>
            <tr class="separador"><td colspan="2">Activas <em>1</em></td></tr>
            <tr><td><h1>Chrome</h1></td><td><a href="?accion=cerrar&id=5" class="salir confirm">Cerrar Sesión</a></td></tr></tbody></table>""", "sesiones", "datos_usuario")
        assertEquals(Block.Heading("Activas"), sessions.blocks[0])
        assertEquals(listOf(Link("Cerrar Sesión", "${course}sesiones?accion=cerrar&id=5", needsConfirmation = true)), (sessions.blocks[1] as Block.Item).links)
    }

    @Test fun repeatedStatisticsAreShownOnce() {
        val section = """<h1>Prom.</h1><table class="detalle"><tbody><tr><th>Promedio</th><td>4.9</td></tr></tbody></table>"""
        assertEquals(2, page(section + section).blocks.size)
        assertEquals(4, page(section + section.replace("Prom.", "P1")).blocks.size)
    }

    @Test fun routes() {
        for (path in listOf("foro/", "foro/o/12", "notas/alumno?x=1", "", "calendario/evento", "historial/", "encuestas/")) assertTrue(path, SiteRoutes.isNative(course + path))
        for (path in listOf("calendario/", "encuestas/o/1", "asistencias2/attendance_take?id=1", "material_docente/bajar?id=1", "integrantes/postular")) assertFalse(path, SiteRoutes.isNative(course + path))
        assertTrue(SiteRoutes.isNative("https://www.u-cursos.cl/ingenieria/2/"))
        assertFalse(SiteRoutes.isNative("https://www.u-cursos.cl/"))
        assertFalse(SiteRoutes.isNative("https://example.com/foro/"))
        assertFalse(SiteRoutes.isNative("https://www.u-cursos.cl.example.com/foro/"))
        assertTrue(SiteRoutes.isDownload("${course}datos_curso/bajar_programa?id=1"))
    }

    @Test fun testsListSaysHowEachOneIs() {
        val item = page(
            """<table><thead><tr><th>Nº</th><th>Test</th><th>Estado</th></tr></thead><tbody><tr><td>1</td><td><a href="responder?id=5">Test 1</a></td>
               <td><h1>Finalizado <div class="pill warn">Entrega Incompleta</div> <em>1 preguntas sin responder</em></h1><h2>Desde hoy hasta mañana</h2></td></tr></tbody></table>""",
            "tests/", "tests",
        ).blocks.single() as Block.Item
        assertEquals("Test 1", item.title)
        assertEquals("${course}tests/responder?id=5", item.url)
        assertEquals("Finalizado · 1 preguntas sin responder\nDesde hoy hasta mañana", item.subtitle)
        assertEquals(listOf(Pill("Entrega Incompleta", Tone.WARN)), item.pills)
    }

    @Test fun finishedTestReview() {
        val url = "${course}tests/preguntas_revisar?id=5"
        val p = PageParser.parse(
            """<html><head><title>Test 1</title></head><body class="mdc-typography ucursos"><span class="mdc-toolbar__title">Test de prueba&nbsp;</span><main class="revisar"><form method="post"><input type="hidden" name="id" value="5">
               <nav><button name="to" value="1" class="mdc-tab mdc-tab--active"><i>o</i><span class="mdc-tab__icon-text">Pagina 1</span></button>
               <button name="to" value="2" class="mdc-tab"><i>o</i><span class="mdc-tab__icon-text">Pagina 2</span></button></nav>
               <div class="preg-wrap alternativa"><section class="posicion"><h2>Pregunta</h2><h1><small>#</small>1</h1></section>
               <div class="pregunta-pregunta"><p>¿Cuál?</p></div>
               <div class="mdc-form-field"><input type="radio" value="0" checked disabled><label>A) Una</label></div>
               <div class="mdc-form-field"><input type="radio" value="1" disabled><label>B) Otra <em>2 puntos</em></label></div>
               <div class="revisar"><span><em>0</em> puntos</span></div></div>
               <div class="preg-wrap desarrollo"><section class="posicion"><h1><small>#</small>2</h1></section><div class="pregunta-pregunta">¿Por qué?</div>
               <div class="mdc-card__subtitle">Porque sí</div><div class="revisar conpuntos"><span><em>2</em> puntos</span></div>
               <section class="comentarios"><p><em>Comentarios:</em> </p></section></div></form></main></body></html>""", url,
        )
        assertEquals(listOf(Tab("Pagina 1", "$url&pag=1", true), Tab("Pagina 2", "$url&pag=2", false)), p.tabs)
        assertEquals("Test de prueba", p.place.title)
        val (choice, written) = p.blocks.map { it as Block.Question }
        assertEquals("#1", choice.number)
        assertEquals(listOf(Answer("A) Una", "", true), Answer("B) Otra", "2 puntos", false)), choice.options)
        assertEquals("0 puntos" to Tone.WRONG, choice.points to choice.tone)
        assertEquals("Porque sí", written.answer)
        assertEquals(Tone.OK, written.tone)
        assertEquals("", written.comments)
    }

    @Test fun peerReviewResults() {
        val (charts, item) = page(
            """<div class="chart"><canvas id="c1"></canvas></div><script>new Chart( 'c1', {"type":"radar","data":{"labels":["P1","P2","P3"],"datasets":[
               {"label":"Persona","data":[5,4,3],"borderColor":"rgba( 43,131,207, 1)"}]},"options":{"scale":{"ticks":{"min":1,"max":5}}}} );</script>
               <table><thead><tr><th>Nº</th><th>Pregunta</th><th>Respuestas</th><th>Promedio</th></tr></thead><tbody><tr><td>1</td><td>Participó</td>
               <td><div class="likert"><div style="flex:4"></div><div style="flex:3;background-color:#0571b0" title="Muy de Acuerdo: 3"></div></div></td><td>Muy de Acuerdo</td></tr></tbody></table>""",
            "coevaluaciones/detalle?id=1", "coevaluaciones",
        ).blocks
        val chart = (charts as Block.Charts).charts.single()
        assertEquals(Series("Persona", listOf(5f, 4f, 3f), Tone.INFO), chart.series.single())
        assertEquals(5f, chart.max)
        assertEquals(listOf(Part("Muy de Acuerdo", 3f, color = 0xFF0571B0.toInt())), (item as Block.Item).parts)
        assertEquals(listOf(Cell("Muy de Acuerdo", "3"), Cell("Promedio", "Muy de Acuerdo")), item.cells)
    }

    @Test fun pieChartOfTheUsersTasks() {
        val shares = page(
            """<table class="detalle"><tbody><tr><th>Resumen</th><td><div class="viz" id="v1"></div><script>x( 'v1', function() {
               new google.visualization.DataTable( { cols: [{"type":"string","label":""},{"type":"number","label":0}] } ); data.addRows( [[" Entregada",16],[" Cerrada",11]] );
               var chart = new google.visualization.PieChart( n ); var options = {"colors":["#44cc44","#cc4444"]}; } );</script></td></tr></tbody></table>""",
            "tareas_usuario/", "tareas_usuario",
        ).blocks.single() as Block.Shares
        assertEquals("Resumen" to "27", shares.label to shares.value)
        assertEquals(listOf(Share("Entregada", 16f, "16", Tone.OK), Share("Cerrada", 11f, "11", Tone.WRONG)), shares.shares)
    }

    @Test fun gradePage() {
        val list = page(
            """<table><thead><tr><th>Evaluación</th><th>P1</th><th>Prom.</th></tr></thead><tr class="separador"><td colspan="0">Controles</td></tr><tbody>
               <tr class="nuevo"><td><h1>Control 1 <a class="opcion stats" href="?id_evaluacion=7&escala=0&_modal=1#estadisticas"><span class="tooltip">Estadísticas</span></a></h1><h2>12 Sep</h2></td>
               <td><h1><span class="wrong">3.4</span></h1><h2>1/1</h2></td><td><h1 class="strong"><span class="wrong">3.4</span></h1><h2 class="hover">
               <form id="correo_1" action="${course}correo/mensaje" method="post"><input type="hidden" name="c[tema]" value="Consulta"><a href="javascript:x()">Consultar...</a></form></h2></td></tr></tbody></table>""",
            "notas/alumno", "notas",
        )
        val item = list.blocks.last() as Block.Item
        assertEquals(emptyList<Link>(), item.links)
        assertEquals("${course}notas/alumno?id_evaluacion=7&escala=0", item.url)
        assertEquals(item, Grades.find(item.url!!, list))
        assertNull(Grades.find("${course}notas/alumno?id_evaluacion=0&escala=1", list))

        val chart = Block.Charts(emptyList())
        val mean = Block.Field("Promedio", "3.5")
        val other = Block.Field("Promedio", "3.0")
        val blocks = Grades.page(item.copy(detail = "Bien&lt;br /&gt;hecho"), listOf(Block.Heading("P1"), other, chart, Block.Heading("P2"), mean, chart, Block.Heading("Prom."), mean, chart), "Estadísticas", "Detalle")
        val top = blocks.first() as Block.Grade
        assertEquals(listOf("Control 1", "Controles", "12 Sep"), listOf(top.title, top.category, top.date))
        assertEquals(Cell("Prom.", "3.4", Tone.WRONG), top.value)
        assertEquals("${course}correo/mensaje", top.consult?.url)
        assertEquals(listOf("c[tema]" to "Consulta"), top.consult?.post)
        assertEquals(listOf(chart, Block.Heading("Estadísticas"), mean, Block.Heading("Detalle"), Block.Text("Bien<br>hecho"), Block.Heading("P1"), chart, other), blocks.drop(1))
    }

    @Test fun gradesOfTheClass() {
        val p = PageParser.parse(
            """<h3 id="estadisticas">Estadísticas para Control 1</h3><div class="stats"><h1>P1 (1/4)</h1><table class="detalle"><tbody><tr><th>Promedio</th><td>3.5</td></tr></tbody></table>
               <div class="sub"><div class="viz chart" id="v1"><span class="espera"></span></div><script>x( 'v1', function() {
               var data = new google.visualization.DataTable( { cols: [{"type":"string","label":""},{"type":"number","label":"curso"},{"type":"number","label":"estudiante"}] } );
               data.addRows( [[" [1,2[",1,null],[" [2,3[",null,9],[" [6,7]",0,null]] ); var chart = new google.visualization.BarChart( n ); } );</script></div></div>""",
            "${course}notas/alumno?id_evaluacion=1&_modal=1",
        )
        assertEquals("Estadísticas para Control 1", p.place.title)
        val chart = (p.blocks.last() as Block.Charts).charts.single()
        assertTrue(chart.isHistogram)
        assertEquals(listOf("[1,2[", "[2,3[", "[6,7]"), chart.names)
        assertEquals(listOf(listOf(1f, 0f, 0f), listOf(0f, 9f, 0f)), chart.series.map { it.values })
    }

    @Test fun attendanceCountsOfAClass() {
        val item = page(
            """<table><thead><tr><th>Nº</th><th>Título</th><th>Asistida</th><th>Atraso</th><th>Inasistencia</th></tr></thead><tbody><tr><td>1</td><td><h1><a href="asistencia?id=1">Clase 1</a></h1></td>
               <td class="ok"><h1>50</h1></td><td class="warn"><h1>0</h1></td><td class="wrong"><h1>51</h1></td></tr></tbody></table>""", "asistencias2/", "asistencias2",
        ).blocks.single() as Block.Item
        assertEquals(listOf(Part("Asistida", 50f, Tone.OK), Part("Inasistencia", 51f, Tone.WRONG)), item.parts)
        assertNull(item.value)
    }

    @Test fun visibilityOfAGroupsSections() {
        val form = (page(
            """<form method="post"><table><thead><tr><th>Nº</th><th class="group">Categoría</th><th>Servicio</th><th>Visibilidad</th></tr></thead><tbody>
               <tr><td>1</td><td>Académico</td><td><h1>Enlaces</h1><h2>Enlaces a sitios.</h2></td><td><select name="v[3]"><option value="1">Grupo</option><option value="0" selected>Desactivado</option></select></td></tr>
               <tr><td>2</td><td>Académico</td><td><h1>Material</h1></td><td><select name="v[5]"><option value="1">Grupo</option></select></td></tr></tbody></table>
               <input type="submit" value="Guardar"></form>""", "servicios_comunidades/visibilidades", "servicios_comunidades",
        ).blocks.single() as Block.Form).form
        assertTrue(form.isComplete)
        assertEquals(listOf("Académico", "Enlaces", "Material"), form.fields.map { it.label })
        val links = form.fields[1] as SiteForm.Choice
        assertEquals("0" to "Enlaces a sitios.", links.selected to links.note)
    }

    @Test fun formWithControlsAllOverARowIsLeftToTheSite() {
        val form = page("""<form method="post"><table><tr><td><input type="checkbox" name="a" value="1"></td><td><input type="text" name="b"></td></tr></table><input type="submit" value="Guardar"></form>""")
        assertFalse((form.blocks.single() as Block.Form).form.isComplete)
    }

    @Test fun formWithAnUnknownUploadIsLeftToTheSite() {
        val form = page("""<form method="post"><table><tr><th>Archivo</th><td><input type="hidden" name="_file2" value="1"><input type="hidden" name="archivo"></td></tr></table><input type="submit" value="Enviar"></form>""")
        assertFalse((form.blocks.single() as Block.Form).form.isComplete)
    }

    @Test fun groupsAreNativeAndHaveAHistoryOfTheirOwn() {
        val group = "${course}grupos/1/8/"
        assertTrue(SiteRoutes.isNative(group))
        assertTrue(SiteRoutes.isNative("${course}tests/preguntas_revisar?id=5&pag=2"))
        assertFalse(SiteRoutes.isNative("${course}tests/preguntas?id=5"))
        val sections = SitePlace.withHistory(listOf(SitePlace.Section("Foro", "${group}foro/", null, true)), "Historial")
        assertEquals("${group}historial/", sections[1].url)
    }

    @Test fun coursesHaveTheIconOfTheRole() {
        fun row(cargo: String, title: String) = """<tr class="curso"><td class="objetoflex"><div class="cargo$cargo"><img src="https://static.u-cursos.cl/imglocal/instituciones/x.svg" class="icono"></div>
            <div><h1><a href="https://www.u-cursos.cl/x/2026/2/$title/1/">$title</a></h1><h2>$title-1</h2></div></td></tr>"""
        val page = PageParser.parse(
            """<html><body class="logeado"><div id="body" class="ucursos todos_cursos focus"><table><tbody>
               ${row(" cargo-alumno", "XX1001")}${row(" cargo-ayudante", "XX1002")}${row("", "XX1003")}</tbody></table></div></body></html>""",
            "https://www.u-cursos.cl/usuario/0a/todos_cursos/",
        )
        assertEquals(
            listOf("https://static.u-cursos.cl/images/cargos/alumno.svg", "https://static.u-cursos.cl/images/cargos/ayudante.svg", "https://static.u-cursos.cl/imglocal/instituciones/x.svg"),
            page.blocks.filterIsInstance<Block.Item>().map { it.icon },
        )
    }

    @Test fun semestersFold() {
        val page = PageParser.parse(
            """<html><body class="logeado"><div id="body" class="ucursos cursos_departamento focus"><ul>
               <li id="2026.3"><a href="?id=2026.3#2026.3">Verano 2026</a><ul><li><a href=".?_hook=periodo&amp;periodo=2026.3&amp;departamento=1">Departamento A</a></li></ul></li>
               <li id="2026.2"><a href="?id=2026.2#2026.2">Primavera 2026</a></li></ul></div></body></html>""",
            "https://www.u-cursos.cl/x/2/cursos_departamento/indice",
        )
        val (open, closed) = page.blocks.map { it as Block.Fold }
        assertEquals("Verano 2026", open.text)
        assertEquals(true, open.isOpen)
        val row = open.rows!!.single() as Block.Item
        assertEquals("Departamento A", row.title)
        assertEquals("https://www.u-cursos.cl/x/2/cursos_departamento/?_hook=periodo&periodo=2026.3&departamento=1", row.url)
        assertEquals(true, row.isNested)
        assertEquals(Block.Fold("Primavera 2026", "https://www.u-cursos.cl/x/2/cursos_departamento/indice?id=2026.2", null, isOpen = false), closed)
    }
}
