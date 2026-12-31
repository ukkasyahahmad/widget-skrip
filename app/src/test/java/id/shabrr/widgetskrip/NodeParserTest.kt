package id.shabrr.widgetskrip

import org.junit.Assert.*
import org.junit.Test

class NodeParserTest {
    @Test fun contohManualTerparse() {
        assertEquals("column", contohManual.type)
        assertEquals(2, contohManual.children.size)
    }
    @Test fun nodeTakDikenalDitolak() {
        assertThrows(IllegalArgumentException::class.java) {
            NodeParser.parse("""{"type":"video"}""")
        }
    }
    @Test fun kolomLebihDariSepuluhDitolak() {
        val kids = (1..11).joinToString(",") { """{"type":"text","text":"x"}""" }
        assertThrows(IllegalArgumentException::class.java) {
            NodeParser.parse("""{"type":"column","children":[$kids]}""")
        }
    }
}
