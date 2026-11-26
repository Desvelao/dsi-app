package app.dsi_app.core.dsi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VCardTest {
    private val card = "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Alice Martín\r\n" +
        "SOURCE:https://alice.example.org/alice.vcf\r\n" +
        "X-CUSTOM;FOO=\"a;b:c\";BAR=1:keep me\\, exactly\r\n" +
        "NOTE:a very long line that is folded over\r\n  several physical lines for the test\r\n" +
        "item1.EMAIL;TYPE=work:alice@example.org\r\nEND:VCARD\r\n"

    @Test
    fun parsesNamesParamsAndGroups() {
        val v = VCard.parse(card)
        assertEquals("Alice Martín", v.first("FN")?.text)
        val x = v.first("X-CUSTOM")!!
        assertEquals("a;b:c", x.param("FOO"))
        assertEquals("keep me, exactly", x.text)
        assertEquals("item1", v.first("EMAIL")?.group)
    }

    @Test
    fun unfoldsLongLines() {
        assertEquals(
            "a very long line that is folded over several physical lines for the test",
            VCard.parse(card).first("NOTE")?.text,
        )
    }

    @Test
    fun roundTripKeepsUnknownPropertiesByteForByte() {
        assertEquals(card, VCard.parse(card).serialize())
    }

    @Test
    fun editedPropertyIsRegenerated() {
        val v = VCard.parse(card).with("FN", listOf(VProperty("FN", value = "Alicia")))
        assertTrue(v.serialize().contains("FN:Alicia\r\n"))
        assertTrue(v.serialize().contains("X-CUSTOM;FOO=\"a;b:c\";BAR=1:keep me\\, exactly\r\n"))
        assertEquals("FN", v.properties[1].name) // kept its position
    }

    @Test
    fun longGeneratedLinesAreFolded() {
        val out = VProperty("NOTE", value = "x".repeat(200)).serialize()
        assertTrue(out.lines().all { it.length <= 75 })
        assertEquals("x".repeat(200), VCard.parse("BEGIN:VCARD\r\n$out\r\nEND:VCARD").first("NOTE")?.value)
    }

    @Test
    fun foldingCountsOctetsAndKeepsCharactersWhole() {
        // Emoji are surrogate pairs (4 octets), accents 2 octets: no physical line may exceed 75 octets and nothing may be split.
        val value = "é😀日".repeat(60)
        val out = VProperty("NOTE", value = value).serialize()
        assertTrue(out.split("\r\n").all { it.toByteArray(Charsets.UTF_8).size <= 75 })
        assertEquals(value, VCard.parse("BEGIN:VCARD\r\n$out\r\nEND:VCARD").first("NOTE")?.value)
    }

    @Test
    fun rejectsMissingEnvelope() {
        assertFailsWith<VCardParseException> { VCard.parse("FN:x") }
        assertFailsWith<VCardParseException> { VCard.parse("BEGIN:VCARD\nFN:x") }
    }
}

class VCardParseAllTest {
    private val a = "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:A\r\nX-ODD;P=1:keep\r\nEND:VCARD\r\n"
    private val b = "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:B\r\nEND:VCARD\r\n"

    @Test
    fun readsEveryCardAndKeepsThemByteForByte() {
        val cards = VCard.parseAll(a + b)
        assertEquals(listOf("A", "B"), cards.map { it.first("FN")?.text })
        assertEquals(a + b, cards.joinToString("") { it.serialize() })
    }

    @Test
    fun rejectsUnterminatedAndEmpty() {
        assertFailsWith<VCardParseException> { VCard.parseAll(a + "BEGIN:VCARD\r\nFN:C\r\n") }
        assertFailsWith<VCardParseException> { VCard.parseAll("nothing here") }
    }

    @Test
    fun parseStillReadsTheFirstCardOnly() = assertEquals("A", VCard.parse(a + b).first("FN")?.text)

    @Test
    fun parseAllReadsSeveralCardsAndTabFolds() {
        val cards = VCard.parseAll("BEGIN:VCARD\r\nFN:A\r\nNOTE:one\r\n\ttwo\r\nEND:VCARD\r\nBEGIN:VCARD\r\nFN:B\r\nEND:VCARD\r\n")
        assertEquals(2, cards.size)
        assertEquals("onetwo", cards[0].first("NOTE")?.value)
    }

    @Test
    fun quotedParamValuesMayContainColons() {
        val p = VCard.parse("BEGIN:VCARD\r\nX-A;LABEL=\"a:b\":value:with:colons\r\nEND:VCARD").first("X-A")
        assertEquals("a:b", p?.param("LABEL"))
        assertEquals("value:with:colons", p?.value)
    }

    @Test
    fun missingEndAndLineWithoutColonAreRejected() {
        assertFailsWith<VCardParseException> { VCard.parse("BEGIN:VCARD\r\nFN:x\r\n") }
        assertFailsWith<VCardParseException> { VCard.parse("BEGIN:VCARD\r\nnocolon\r\nEND:VCARD") }
    }

    @Test
    fun parseAcceptsLeadingBomAndTrailingSpacesOnBeginEnd() {
        val cards = VCard.parseAll("\uFEFFBEGIN:VCARD  \r\nVERSION:4.0\r\nFN:Ana\r\nEND:VCARD \r\n")
        assertEquals(1, cards.size)
    }
}
