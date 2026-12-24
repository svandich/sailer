package cl.erz.sailer.page

import cl.erz.sailer.page.SiteForm.Choice
import cl.erz.sailer.page.SiteForm.Option
import cl.erz.sailer.page.SiteForm.Submit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class FormStateTest {

    private val title = SiteForm.Text("e[titulo]", "Título", "", SiteForm.TextKind.LINE, "", 0, true)
    private val from = SiteForm.Date("e[ini]", "Desde", null, true)
    private val fromTime = SiteForm.Time("e[hini]", "", "", true)
    private val to = SiteForm.Date("e[fin]", "Hasta", null, true)
    private val toTime = SiteForm.Time("e[hfin]", "", "", true)
    private val allDay = SiteForm.Check("e[todo]", "Todo el día", "1", false, hidesTimes = true, isRequired = false)
    private val repeat = Choice("e[repetir]", "Repetir", listOf(Option("", "No"), Option("+1 week", "Cada semana")), "", null, false)
    private val until = SiteForm.Date("e[repetir_hasta]", "Hasta", null, false)
    private val kind = Choice("e[tipo]", "Tipo", listOf(Option("", ""), Option("+", "Otro...")), "", "tmp_e[tipo]", false)
    private val save = Submit("Guardar", null, "Guardar")
    private val event = SiteForm("https://www.u-cursos.cl/x", false,
        listOf(SiteForm.Hidden("csrf", "c"), title, from, fromTime, to, toTime, allDay, repeat, until, kind), listOf(save))

    @Test fun endFollowsStart() {
        val state = FormState(event)
        assertFalse(state.isChanged)
        state.setDate(from, LocalDate.of(2026, 12, 24))
        assertEquals(LocalDate.of(2026, 12, 24), state.date(to))
        // Midnight in Chile, in summer time.
        assertEquals("1798081200", state[from])
        state.setTime(fromTime, LocalTime.of(8, 30))
        assertEquals("08:30", state[fromTime])
        assertEquals("10:00", state[toTime])
        state.setDate(to, LocalDate.of(2026, 12, 20))
        assertEquals(LocalDate.of(2026, 12, 20), state.date(from))
        state.setTime(fromTime, LocalTime.of(23, 0))
        assertEquals("23:59", state[toTime])
        assertTrue(state.isChanged)
    }

    @Test fun fieldsShowWhenTheyApply() {
        val state = FormState(event)
        assertFalse(state.isShown(repeat))
        state.setDate(from, LocalDate.of(2026, 12, 24))
        assertTrue(state.isShown(repeat))
        assertFalse(state.isShown(until))
        state[repeat] = "+1 week"
        assertTrue(state.isShown(until))
        state.setDate(to, LocalDate.of(2026, 12, 25))
        assertFalse(state.isShown(repeat) || state.isShown(until))
        assertTrue("e[repetir]" to "" in state.encode(save))
        state[allDay] = "1"
        assertFalse(state.isShown(fromTime))
    }

    @Test fun requiredFields() {
        val state = FormState(event)
        assertEquals(listOf(title, from, fromTime, to, toTime), state.missing(save) { false })
        state[title] = "Prueba"
        state.setDate(from, LocalDate.of(2026, 12, 24))
        state[allDay] = "1"
        assertTrue(state.missing(save) { false }.isEmpty())
    }

    @Test fun otherChoiceIsSentAsTheChoice() {
        val state = FormState(event)
        state[kind] = "+"
        state.setOther(kind, " Estudio ")
        val sent = state.encode(save)
        assertEquals(listOf("Estudio"), sent.filter { it.first == "e[tipo]" }.map { it.second })
        assertTrue("csrf" to "c" in sent)
        assertTrue("e[repetir_hasta]" to "0" in sent)
        assertTrue(sent.none { it.first == "e[todo]" })
    }

    @Test fun scheduledMail() {
        val ana = SiteForm.Recipient("c[d][1]", "1", "Ana", "Estudiante", false)
        val beto = SiteForm.Recipient("c[d][2]", "1", "Beto", "Estudiante", false)
        val people = SiteForm.Recipients("", "Destinatarios", listOf(ana, beto), true)
        val attachments = SiteForm.File("archivos[]", "Adjuntos", false)
        val day = SiteForm.Date("c[fecha]", "Fecha de Envío", null, true, group = "programar")
        val send = Submit("Enviar", null, "Enviar")
        val schedule = Submit("Programar", "programar", "1", "programar")
        val state = FormState(SiteForm("https://www.u-cursos.cl/x", true, listOf(people, attachments, day), listOf(send, schedule)))
        assertEquals(listOf(people), state.missing(send) { false })
        state.setChecked(beto, true)
        assertTrue(state.missing(send) { false }.isEmpty())
        assertEquals(
            listOf("c[d][2]" to "1", "archivos[]" to "", "archivos[0]" to "a.pdf", "c[fecha]" to "0"),
            state.encode(send, mapOf(attachments to listOf("a.pdf"))),
        )
        state.openGroups += "programar"
        assertEquals(listOf(day), state.missing(schedule) { false })
        assertTrue(state.missing(send) { false }.isEmpty())
        assertEquals("programar" to "1", state.encode(schedule).last())
    }

    @Test fun uploadAnswers() {
        assertEquals("tmp/a.pdf", FormState.uploadAnswer("\"tmp\\/a.pdf\""))
        assertEquals("a,b", FormState.uploadAnswer("[\"a\",\"b\"]"))
        assertNull(FormState.uploadAnswer("{\"error\":\"x\"}"))
        assertNull(FormState.uploadAnswer(""))
    }
}
