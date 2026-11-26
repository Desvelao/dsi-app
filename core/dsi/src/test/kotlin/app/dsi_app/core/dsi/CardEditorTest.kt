package app.dsi_app.core.dsi

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardEditorTest {
    @Test
    fun editingKeepsUnknownProperties() {
        val base = VCard.parse("BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Old\r\nX-ODD;A=1:keep\r\nEND:VCARD\r\n")
        val out = CardEditor.apply(base, EditorForm(fn = "New", email = "a@b.c", socials = listOf(DsiSocial("github", "me"))))
        val s = out.serialize()
        assertTrue(s.contains("X-ODD;A=1:keep\r\n"))
        assertEquals("New", DsiCard(out).fn)
        assertEquals("a@b.c", DsiCard(out).email)
        assertEquals("github", DsiCard(out).socials.single().platform)
    }

    @Test
    fun untouchedFieldsKeepExtraEntriesParamsAndMultiPartOrg() {
        val base = VCard.parse(
            "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Old\r\nORG:Acme;Sales\r\nEMAIL;TYPE=work:a@b.c\r\nEMAIL;TYPE=home:d@e.f\r\n" +
                "TEL;TYPE=cell:123\r\nEND:VCARD\r\n",
        )
        val form = CardEditor.formOf(DsiCard(base))
        // Nothing changed: the card is byte-identical.
        assertEquals(base.serialize(), CardEditor.apply(base, form).serialize())
        // Changing the name leaves the other fields alone.
        val s = CardEditor.apply(base, form.copy(fn = "New")).serialize()
        assertTrue(s.contains("FN:New\r\n") && s.contains("ORG:Acme;Sales\r\n"))
        assertTrue(s.contains("EMAIL;TYPE=work:a@b.c\r\n") && s.contains("EMAIL;TYPE=home:d@e.f\r\n") && s.contains("TEL;TYPE=cell:123\r\n"))
        // Changing the first email keeps its params and the second email.
        val e = CardEditor.apply(base, form.copy(email = "x@y.z")).serialize()
        assertTrue(e.contains("EMAIL;TYPE=work:x@y.z\r\n") && e.contains("EMAIL;TYPE=home:d@e.f\r\n"))
    }

    @Test
    fun blankFieldsAreRemovedAndCardRoundTrips() {
        val out = CardEditor.apply(null, EditorForm(fn = "Dani", feeds = listOf(DsiFeed("https://x/f.xml", "en", listOf("a", "b")))))
        val again = DsiCard.parse(out.serialize())
        assertEquals("Dani", again.fn)
        assertEquals(listOf("a", "b"), again.feeds.single().tags)
        assertEquals(null, again.email)
    }

    @Test
    fun identityAddsPreferredKeyAndDemotesOldOne() {
        val first = CardEditor.withIdentity(CardEditor.apply(null, EditorForm("Dani")), "https://d.example/d.vcf", "AAAA")
        val second = CardEditor.withIdentity(first, "https://d.example/d.vcf", "BBBB")
        val c = DsiCard.parse(second.serialize())
        assertEquals("BBBB", c.currentKey()?.b64)
        assertEquals(2, c.keys.size)
        assertEquals("01", c.dsiRevision)
        assertEquals("https://d.example/d.vcf", c.source)
    }

    @Test
    fun identityDoesNotDuplicateAnExistingKey() {
        val first = CardEditor.withIdentity(CardEditor.apply(null, EditorForm("Dani")), "https://d.example/d.vcf", "AAAA")
        val second = CardEditor.withIdentity(CardEditor.withIdentity(first, "https://d.example/d.vcf", "BBBB"), "https://d.example/d.vcf", "AAAA")
        val c = DsiCard.parse(second.serialize())
        assertEquals(2, c.keys.size)
        assertEquals("AAAA", c.currentKey()?.b64)
        assertEquals(1, c.keys.count { it.pref })
    }

    @Test
    fun spkiRoundTrip() {
        val raw = ByteArray(32) { it.toByte() }
        assertContentEquals(raw, Ed25519Keys.rawFromB64(Ed25519Keys.spkiB64(raw)))
        assertTrue(Ed25519Keys.spkiB64(raw).startsWith("MCowBQYDK2VwAyEA"))
    }
}
