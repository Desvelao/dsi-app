package app.dsi_app.core.dsi.rss

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MiniXmlTest {
    @Test
    fun malformedInputThrows() {
        for (bad in listOf("", "text", "<a", "<a>", "<a><b></a></b>", "<a x=1/>", "<a x=\"1/>", "<a><![CDATA[x</a>", "<!-- never closed <a/>", "<a></a")) {
            assertFailsWith<XmlParseException>(bad) { MiniXml.parse(bad) }
        }
    }

    @Test
    fun depthIsLimited() {
        val deep = "<a>".repeat(100) + "</a>".repeat(100)
        assertFailsWith<XmlParseException> { MiniXml.parse(deep) }
        MiniXml.parse("<a>".repeat(20) + "</a>".repeat(20))
    }

    @Test
    fun doctypeEntitiesAreNeverExpanded() {
        val n = MiniXml.parse("<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x \"BOOM\">]><r>&x;</r>")
        assertEquals("r", n.name)
        assertEquals(false, n.text.contains("BOOM"))
    }

    @Test
    fun entitiesCdataCommentsAndPrefixes() {
        val n = MiniXml.parse("<r xmlns:dc=\"u\"><!-- c --><dc:creator>A &amp; B &#65;</dc:creator><t><![CDATA[<raw>]]></t></r>")
        assertEquals("A & B A", n.childText("creator"))
        assertEquals("<raw>", n.childText("t"))
    }
}
