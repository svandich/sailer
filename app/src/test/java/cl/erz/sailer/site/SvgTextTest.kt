package cl.erz.sailer.site

import org.junit.Assert.assertEquals
import org.junit.Test

class SvgTextTest {
    @Test fun initialsHaveTheirSizeSpelledOut() {
        assertEquals(
            """<svg width="6"><circle r="3"/><text transform="translate(3 4) scale(0.03)" style="fill:#fff;font-size:100px;font-family:sans-serif">PR</text></svg>""",
            SvgText.spellOut("""<svg width="6"><circle r="3"/><text x="3" y="4" style="fill:#fff;font:3px sans-serif">PR</text></svg>"""),
        )
        val other = """<svg><path d="M0 0"/><text x="1">a</text></svg>"""
        assertEquals(other, SvgText.spellOut(other))
    }
}
