package app.dsi_app.core.dsi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PhoneNumberTest {
    @Test
    fun formattingIsRemoved() {
        val n = PhoneNumber(" +34 (600) 11-22.33 ")
        assertEquals("+34600112233", n.dialable)
        assertEquals("+34 (600) 11-22.33", n.storable)
        assertNull(n.extension)
    }

    @Test
    fun telUriLosesTheSchemeAndParameters() {
        val n = PhoneNumber("tel:+1-555-123;ext=12")
        assertEquals("+1-555-123;ext=12", n.display)
        assertEquals("+1555123", n.dialable)
        assertEquals("12", n.extension)
        assertEquals("+1555123;12", n.storable)
        assertEquals("7042", PhoneNumber("TEL:7042;phone-context=example.com").dialable)
    }

    @Test
    fun writtenExtensionsAreNotGluedToTheNumber() {
        for (s in listOf("555 1234 ext. 12", "555 1234 ext 12", "555 1234, extension 12", "555 1234 x12", "5551234x12")) {
            assertEquals("5551234", PhoneNumber(s).dialable, s)
            assertEquals("12", PhoneNumber(s).extension, s)
        }
    }

    @Test
    fun serviceCodesKeepStarAndHash() {
        assertEquals("*123#", PhoneNumber("*123#").dialable)
        assertEquals("*123#", PhoneNumber("tel:*123%23").dialable)
    }

    @Test
    fun undialableValuesHaveNoNumber() {
        assertNull(PhoneNumber("ask me").dialable)
        assertNull(PhoneNumber("1-800-FLOWERS").dialable)
        assertNull(PhoneNumber("+").dialable)
        assertEquals("1-800-FLOWERS", PhoneNumber("1-800-FLOWERS").storable)
    }

    @Test
    fun cardListsEveryPhoneEmailAndWebLink() {
        val card = DsiCard.parse(
            "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:A\r\nTEL:111\r\nTEL;VALUE=uri:tel:222\r\nTEL:\r\nEMAIL:a@b.c\r\nEMAIL:d@e.f\r\n" +
                "URL:https://a.example\r\nX-SOCIAL;PLATFORM=web:https://b.example\r\nX-SOCIAL;PLATFORM=irc:nick\r\nEND:VCARD\r\n",
        )
        assertEquals(listOf("111", "222"), card.phones.map { it.dialable })
        assertEquals(listOf("a@b.c", "d@e.f"), card.emails.map { it.address })
        assertEquals(listOf("https://a.example", "https://b.example"), card.webLinks)
    }

    @Test
    fun typesBecomeLabels() {
        fun card(lines: String) = DsiCard.parse("BEGIN:VCARD\r\nVERSION:4.0\r\nFN:A\r\n$lines\r\nEND:VCARD\r\n")
        val phones = card(
            listOf(
                "TEL;TYPE=cell:1", "TEL;TYPE=HOME,voice:2", "TEL;TYPE=\"work,voice\":3", "TEL;TYPE=work;TYPE=cell:4",
                "TEL;TYPE=fax:5", "TEL;TYPE=home,fax:6", "TEL;WORK;FAX:7", "TEL;TYPE=pager:8", "TEL;TYPE=work,pager:9",
                "TEL;TYPE=voice:10", "TEL:11",
            ).joinToString("\r\n"),
        ).phones
        assertEquals(
            listOf(
                PhoneLabel.MOBILE, PhoneLabel.HOME, PhoneLabel.WORK, PhoneLabel.WORK_MOBILE, PhoneLabel.FAX, PhoneLabel.HOME_FAX,
                PhoneLabel.WORK_FAX, PhoneLabel.PAGER, PhoneLabel.WORK_PAGER, PhoneLabel.OTHER, PhoneLabel.OTHER,
            ),
            phones.map { it.label },
        )
        val emails = card("EMAIL;TYPE=work:a@b.c\r\nEMAIL;TYPE=HOME:d@e.f\r\nEMAIL:g@h.i").emails
        assertEquals(listOf(EmailLabel.WORK, EmailLabel.HOME, EmailLabel.OTHER), emails.map { it.label })
    }

    @Test
    fun repeatedValuesMergeTheirTypes() {
        val card = DsiCard.parse("BEGIN:VCARD\r\nVERSION:4.0\r\nFN:A\r\nTEL;TYPE=work:1\r\nTEL;TYPE=cell:1\r\nEND:VCARD\r\n")
        assertEquals(PhoneLabel.WORK_MOBILE, card.phones.single().label)
    }
}
