package app.dsi_app.core.dsi.rss

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.JdkEd25519
import app.dsi_app.core.dsi.Trust
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FeedTest {
    private val kp = JdkEd25519.testKeyPair(3)
    private val key = JdkEd25519.publicB64(kp)
    private val other = JdkEd25519.publicB64(JdkEd25519.testKeyPair(4))
    private val pub = "Tue, 18 Nov 2026 10:00:00 GMT"

    private fun card(vararg extra: String) = DsiCard.parse(
        (listOf("BEGIN:VCARD", "VERSION:4.0", "FN:A", "SOURCE:https://a.example/a.vcf") + extra + "END:VCARD").joinToString("\r\n"),
    )

    private fun rss(title: String, desc: String, sigHex: String?, keyId: String = key) = """<?xml version="1.0"?>
<rss version="2.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><channel><title>Alice &amp; co</title>
<item><title>$title</title><link>https://a.example/p1</link><guid>p1</guid><pubDate>$pub</pubDate>
<description><![CDATA[$desc]]></description>
${if (sigHex != null) """<signature alg="ed25519" key-id="$keyId">$sigHex</signature>""" else ""}
<enclosure url="https://a.example/i.jpg" type="image/jpeg" length="1"/></item></channel></rss>"""

    private fun signed(title: String, plain: String) =
        JdkEd25519.sign(kp, Trust.feedItemMessage(pub, title, plain))

    @Test
    fun parsesRssKeepingRawPubDateAndSignature() {
        val f = FeedParser.parse(rss("Hello", "<p>First <b>post</b></p>", "abcd"))
        assertEquals("Alice & co", f.title)
        val i = f.items.single()
        assertEquals(pub, i.pubDateRaw)
        assertEquals("First post", i.descriptionPlain)
        assertEquals("https://a.example/i.jpg", i.image)
        assertEquals(ItemSignature("ed25519", key, "abcd"), i.signature)
    }

    @Test
    fun signedItemVerifies() {
        val sig = signed("Hello", "First post")
        val item = FeedParser.parse(rss("Hello", "<p>First post</p>", sig)).items.single()
        assertEquals(SigStatus.SIGNED, FeedVerifier.status(card("KEY;ALG=ed25519;PREF=1:$key"), item, JdkEd25519))
    }

    @Test
    fun tamperedTitleIsInvalid() {
        val sig = signed("Hello", "First post")
        val item = FeedParser.parse(rss("Hello!", "First post", sig)).items.single()
        assertEquals(SigStatus.INVALID, FeedVerifier.status(card("KEY:$key"), item, JdkEd25519))
    }

    @Test
    fun missingSignatureIsUnsignedAndUnknownKeyIsInvalid() {
        val unsigned = FeedParser.parse(rss("Hello", "x", null)).items.single()
        assertEquals(SigStatus.UNSIGNED, FeedVerifier.status(card("KEY:$key"), unsigned, JdkEd25519))
        val wrongKey = FeedParser.parse(rss("Hello", "x", signed("Hello", "x"), keyId = other)).items.single()
        assertEquals(SigStatus.INVALID, FeedVerifier.status(card("KEY:$key"), wrongKey, JdkEd25519))
    }

    @Test
    fun revokedAndRotatedKeysFollowDateRules() {
        val sig = signed("Hello", "x")
        val item = FeedParser.parse(rss("Hello", "x", sig)).items.single()
        val compromised = card("REVKEY;REASON=compromised:$key")
        assertEquals(SigStatus.REVOKED_KEY, FeedVerifier.status(compromised, item, JdkEd25519))
        val rotatedLater = card("REVKEY;REASON=rotated;DATE=\"2027-01-01T00:00:00Z\":$key")
        assertEquals(SigStatus.SIGNED, FeedVerifier.status(rotatedLater, item, JdkEd25519))
        val rotatedBefore = card("REVKEY;REASON=rotated;DATE=\"2026-01-01T00:00:00Z\":$key")
        assertEquals(SigStatus.REVOKED_KEY, FeedVerifier.status(rotatedBefore, item, JdkEd25519))
    }

    @Test
    fun atomIsReadOnlyAndUnsigned() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><title>T</title>
            <entry><id>urn:1</id><title>E</title><updated>2026-11-18T10:00:00Z</updated>
            <link rel="alternate" href="https://a.example/e"/><summary>sum &lt;b&gt;</summary></entry></feed>"""
        val f = FeedParser.parse(atom)
        assertEquals(FeedFormat.ATOM, f.format)
        assertEquals(SigStatus.UNSIGNED, FeedVerifier.status(card("KEY:$key"), f.items.single(), JdkEd25519))
        assertEquals("https://a.example/e", f.items.single().link)
    }

    @Test
    fun rejectsNonFeedAndMalformedXml() {
        assertFailsWith<XmlParseException> { FeedParser.parse("<html></html>") }
        assertFailsWith<XmlParseException> { FeedParser.parse("<rss><channel></rss>") }
        assertFailsWith<XmlParseException> { MiniXml.parse("not xml") }
    }

    @Test
    fun doctypeEntitiesAreNotExpanded() {
        val x = """<?xml version="1.0"?><!DOCTYPE rss [<!ENTITY a "AAAA">]><rss><channel><title>&a;</title></channel></rss>"""
        assertEquals("&a;", FeedParser.parse(x).title)
    }

    @Test
    fun rfc1123DatesAreParsed() {
        assertEquals(java.time.Instant.parse("2026-11-18T10:00:00Z"), Trust.parseDate(pub))
    }

    @Test
    fun sanitizeKeepsFormattingAndDropsActiveContent() {
        val html = HtmlText.sanitize(
            "<p onclick=\"x()\">Hi <b>there</b></p><script>alert(1)</script><img src=\"http://t/p.png\">" +
                "<a href=\"javascript:alert(1)\">bad</a> <a href='https://example.org/a?b=1&amp;c=2' target=_blank>ok</a><iframe src=x></iframe>",
        )
        assertEquals(
            "<p>Hi <b>there</b></p><a>bad</a> <a href=\"https://example.org/a?b=1&amp;c=2\">ok</a>",
            html,
        )
        assertEquals(null, HtmlText.sanitize("<script>x</script>"))
    }

    @Test
    fun sanitizeUnescapesEscapedMarkupOnce() {
        assertEquals("<p>Hi</p>", HtmlText.sanitize("&lt;p&gt;Hi&lt;/p&gt;"))
    }

    @Test
    fun contentEncodedIsPreferredForDisplayButPlainTextStaysTheSignedDescription() {
        val xml = "<rss><channel><title>t</title><item><title>T</title><pubDate>x</pubDate>" +
            "<description>short</description><content:encoded><![CDATA[<p>Full <i>body</i></p>]]></content:encoded></item></channel></rss>"
        val i = FeedParser.parse(xml).items.single()
        assertEquals("short", i.descriptionPlain)
        assertEquals("<p>Full <i>body</i></p>", i.contentHtml)
    }

    @Test
    fun sanitizeKeepsHttpsImagesAndPartsSplitThemOut() {
        val html = HtmlText.sanitize("<p>a</p><img src=\"https://x.example/i.png?a=1&amp;b=2\" alt='A \"pic\"' width=9><p>b</p><img src=\"data:image/png;base64,AA\">")!!
        val parts = HtmlText.parts(html)
        assertEquals(
            listOf(
                HtmlPart.Html("<p>a</p>"),
                HtmlPart.Image("https://x.example/i.png?a=1&b=2", "A \"pic\""),
                HtmlPart.Html("<p>b</p>"),
            ),
            parts,
        )
    }
}
