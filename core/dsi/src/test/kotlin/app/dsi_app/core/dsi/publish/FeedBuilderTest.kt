package app.dsi_app.core.dsi.publish

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.JdkEd25519
import app.dsi_app.core.dsi.rss.FeedParser
import app.dsi_app.core.dsi.rss.FeedVerifier
import app.dsi_app.core.dsi.rss.SigStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedBuilderTest {
    private val kp = JdkEd25519.testKeyPair(5)
    private val key = JdkEd25519.publicB64(kp)
    private val signer = object : FeedSigner {
        override val keyId = key
        override fun signHex(message: ByteArray) = JdkEd25519.sign(kp, message)
    }
    private val card = DsiCard.parse("BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Dani\r\nSOURCE:https://d.example/d.vcf\r\nKEY;ALG=ed25519;PREF=1:$key\r\nEND:VCARD\r\n")
    private val site = SiteInfo("Dani & co", "Notes", "https://d.example/")

    private fun post(id: String, title: String, date: String, html: String = "<p>Hello <b>world</b></p>") =
        BuildPost(id, title, date, html, link = "https://d.example/$id", imageUrl = "https://d.example/assets/images/$id.jpg")

    @Test
    fun builtAndSignedFeedVerifiesWithTheParserAndVerifier() {
        val posts = listOf(post("a", "First: <1>", "2026-11-18T10:00:00Z"), post("b", "Second", "2026-11-19T09:30:00Z")).map { FeedBuilder.sign(it, signer) }
        val parsed = FeedParser.parse(FeedBuilder.build(site, posts))
        assertEquals("Dani & co", parsed.title)
        assertEquals(listOf("Second", "First: <1>"), parsed.items.map { it.title }) // newest first
        assertTrue(parsed.items.all { FeedVerifier.status(card, it, JdkEd25519) == SigStatus.SIGNED })
        assertEquals("https://d.example/assets/images/b.jpg", parsed.items.first().image)
    }

    @Test
    fun controlCharactersAreStrippedAndTheFeedStillParsesAndVerifies() {
        val signed = FeedBuilder.sign(post("a", "Bad\u0001 title\u000B", "2026-11-18T10:00:00Z", "<p>x\u0000y\u001F</p>"), signer)
        val feed = FeedBuilder.build(site, listOf(signed))
        assertFalse(feed.any { it.code < 0x20 && it != '\n' && it != '\t' && it != '\r' })
        val item = FeedParser.parse(feed).items.single()
        assertEquals("Bad title", item.title)
        assertTrue(FeedBuilder.hasValidSignature(signed, card, JdkEd25519))
    }

    @Test
    fun pubDateDoesNotPadTheDay() {
        assertEquals("Thu, 5 Nov 2026 09:00:00 GMT", FeedBuilder.pubDate("2026-11-05T09:00:00Z"))
    }

    @Test
    fun editedTitleInvalidatesTheStoredSignature() {
        val signed = FeedBuilder.sign(post("a", "Original", "2026-11-18T10:00:00Z"), signer)
        assertTrue(FeedBuilder.hasValidSignature(signed, card, JdkEd25519))
        assertFalse(FeedBuilder.hasValidSignature(signed.copy(title = "Edited"), card, JdkEd25519))
        val tampered = FeedParser.parse(FeedBuilder.build(site, listOf(signed.copy(title = "Edited")))).items.single()
        assertEquals(SigStatus.INVALID, FeedVerifier.status(card, tampered, JdkEd25519))
    }

    @Test
    fun rebuildIsDeterministicAndReusesStoredSignatures() {
        val signed = FeedBuilder.sign(post("a", "Same", "2026-11-18T10:00:00Z"), signer)
        assertEquals(FeedBuilder.build(site, listOf(signed)), FeedBuilder.build(site, listOf(signed)))
        assertEquals("Wed, 18 Nov 2026 10:00:00 GMT", FeedBuilder.pubDate("2026-11-18T10:00:00Z"))
    }

    @Test
    fun unsignedPostsHaveNoSignatureElementAndBodyCanContainCdataEnd() {
        val feed = FeedBuilder.build(site, listOf(post("a", "Plain", "2026-11-18T10:00:00Z", "<p>a ]]> b</p>")))
        assertFalse(feed.contains("<signature"))
        assertEquals("a ]]> b", FeedParser.parse(feed).items.single().descriptionPlain)
        assertEquals(SigStatus.UNSIGNED, FeedVerifier.status(card, FeedParser.parse(feed).items.single(), JdkEd25519))
    }
}
