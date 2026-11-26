package app.dsi_app.social.publish

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.Trust
import app.dsi_app.core.dsi.publish.Artifact
import app.dsi_app.core.dsi.publish.Build
import app.dsi_app.core.dsi.publish.FeedSigner
import app.dsi_app.core.dsi.publish.Opml
import app.dsi_app.core.dsi.publish.PostContent
import app.dsi_app.core.dsi.publish.PostFile
import app.dsi_app.core.dsi.publish.ProviderKind
import app.dsi_app.core.dsi.publish.PublishOptions
import app.dsi_app.core.dsi.publish.SiteInfo
import app.dsi_app.core.dsi.VCard
import app.dsi_app.core.dsi.rss.FeedParser
import app.dsi_app.core.dsi.rss.FeedVerifier
import app.dsi_app.core.dsi.rss.SigStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

private object JdkCrypto : Ed25519 {
    override fun verify(publicKeyB64: String, message: ByteArray, signature: ByteArray): Boolean {
        val pub = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyB64)))
        return Signature.getInstance("Ed25519").run { initVerify(pub); update(message); verify(signature) }
    }
}

class ArtifactBuilderTest {
    private val kp: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val key = Base64.getEncoder().encodeToString(kp.public.encoded)
    private val signer = object : FeedSigner {
        override val keyId = key
        override fun signHex(message: ByteArray) = Trust.bytesToHex(Signature.getInstance("Ed25519").run { initSign(kp.private); update(message); sign() })
    }
    private val me = "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Dani\r\nSOURCE:https://d.example/me.vcf\r\nKEY;ALG=ed25519;PREF=1:$key\r\nEND:VCARD\r\n"
    private val site = SiteInfo("Dani", "Notes", "https://d.example")
    private val img = "assets/images/ab12cd-x.jpg"

    private fun post(id: String, title: String, date: String, image: String? = img, sig: String? = null, keyId: String? = null) =
        PostItem(id, "posts/2026/11/18-$id.md", PostContent(title, date, "Hello **world**", image, signature = sig, keyId = keyId))

    private fun input(
        options: PublishOptions, posts: List<PostItem>, shared: List<SharedCard> = emptyList(), signer: FeedSigner? = this.signer, meVcf: String? = me,
    ) = BuildInput(
        options, site, posts, publicUrl = { "https://d.example/$it" }, imageBytes = { if (it == img) byteArrayOf(1, 2, 3) else null },
        meVcf = meVcf, shared = shared, signer = signer, crypto = JdkCrypto, renderMarkdown = { "<p>${it.replace("**", "")}</p>" },
    )

    private val device = PublishOptions.defaults(ProviderKind.FILE_HOST)
    private val host = PublishOptions.defaults(ProviderKind.GIT_HOST)
    private fun BuildOutput.paths() = files.map { it.path }

    @Test
    fun deviceBuildSendsASignedFeedAssetsAndProfileButNoSources() {
        val out = ArtifactBuilder.build(input(device, listOf(post("p1", "First", "2026-11-18T10:00:00Z"))))
        assertEquals(setOf("feeds.rss", img, "me.vcf"), out.paths().toSet())
        val items = FeedParser.parse(String(out.files.first { it.path == "feeds.rss" }.bytes)).items
        assertEquals(SigStatus.SIGNED, FeedVerifier.status(DsiCard.parse(me), items.single(), JdkCrypto))
        assertEquals("https://d.example/$img", items.single().image)
        assertEquals(1, out.signatures.size)
    }

    @Test
    fun storedSignaturesAreReusedAndEditedPostsAreSignedAgain() {
        val first = ArtifactBuilder.build(input(device, listOf(post("p1", "First", "2026-11-18T10:00:00Z"))))
        val s = first.signatures.single()
        val again = ArtifactBuilder.build(input(device, listOf(post("p1", "First", "2026-11-18T10:00:00Z", sig = s.signatureHex, keyId = s.keyId)), signer = null))
        assertTrue("a valid stored signature needs no key", again.signatures.isEmpty() && again.warnings.isEmpty())
        val edited = ArtifactBuilder.build(input(device, listOf(post("p1", "First, edited", "2026-11-18T10:00:00Z", sig = s.signatureHex, keyId = s.keyId))))
        assertEquals(1, edited.signatures.size)
    }

    @Test
    fun withoutAKeyThePostIsPublishedUnsignedWithAWarning() {
        val out = ArtifactBuilder.build(input(device, listOf(post("p1", "First", "2026-11-18T10:00:00Z")), signer = null))
        assertEquals(listOf("unsigned:p1"), out.warnings)
        val item = FeedParser.parse(String(out.files.first { it.path == "feeds.rss" }.bytes)).items.single()
        assertEquals(SigStatus.UNSIGNED, FeedVerifier.status(DsiCard.parse(me), item, JdkCrypto))
    }

    @Test
    fun hostBuildSendsSourcesWithAbsoluteImagesAndNeverLocalFields() {
        val out = ArtifactBuilder.build(input(host, listOf(post("p1", "Hello DSI", "2026-11-18T10:00:00Z", sig = "abcd", keyId = "K"))))
        assertEquals(setOf("feeds/2026/11/18-hello-dsi.md", img, "me.vcf"), out.paths().toSet())
        val text = String(out.files.first { it.artifact == Artifact.SOURCES }.bytes)
        assertTrue(text.contains("image: \"https://d.example/$img\""))
        assertFalse(text.contains("signature") || text.contains("key_id") || text.contains("draft"))
        assertTrue(out.signatures.isEmpty())
    }

    @Test
    fun noneSendsNothingAndSourceCopyIsOptIn() {
        val none = PublishOptions.fromMap(ProviderKind.FILE_HOST, mapOf("build.feed" to "NONE"))
        assertTrue(ArtifactBuilder.build(input(none, listOf(post("p1", "First", "2026-11-18T10:00:00Z")))).files.isEmpty())
        val backup = ArtifactBuilder.build(input(none.copy(sourceCopy = true), listOf(post("p1", "First", "2026-11-18T10:00:00Z"))))
        assertEquals(listOf(Artifact.SOURCES), backup.files.map { it.artifact })
    }

    @Test
    fun sourceCopyAddsSourcesNextToTheDeviceBuiltFeed() {
        val out = ArtifactBuilder.build(input(device.copy(sourceCopy = true), listOf(post("p1", "First", "2026-11-18T10:00:00Z"))))
        assertTrue(Artifact.SOURCES in out.files.map { it.artifact } && Artifact.FEED in out.files.map { it.artifact })
    }

    @Test
    fun sameTitleSameDayDoesNotCollideOnTheHost() {
        val out = ArtifactBuilder.build(input(host, listOf(post("aa", "Same", "2026-11-18T10:00:00Z", image = null), post("bb", "Same", "2026-11-18T11:00:00Z", image = null))))
        assertEquals(2, out.files.filter { it.artifact == Artifact.SOURCES }.map { it.path }.toSet().size)
    }

    @Test
    fun absoluteImageAddressesAreKeptAndNotUploaded() {
        val out = ArtifactBuilder.build(input(device, listOf(post("p1", "First", "2026-11-18T10:00:00Z", image = "https://cdn.example/a.jpg"))))
        assertTrue(Artifact.ASSETS !in out.files.map { it.artifact })
        assertEquals("https://cdn.example/a.jpg", FeedParser.parse(String(out.files.first { it.path == "feeds.rss" }.bytes)).items.single().image)
    }

    private fun card(name: String, vararg extra: String) =
        SharedCard("contacts/$name.vcf", (listOf("BEGIN:VCARD", "VERSION:4.0", "FN:$name", "SOURCE:https://$name.example/$name.vcf") + extra + "END:VCARD").joinToString("\r\n") + "\r\n")

    @Test
    fun connectionsAndFollowingAreBuiltOnTheDeviceFromSharedContactsOnly() {
        val opts = PublishOptions.fromMap(ProviderKind.LOCAL_FOLDER, mapOf("build.connections" to "DEVICE", "build.following" to "DEVICE"))
        val shared = listOf(card("alice", "X-ODD;A=1:keep", "X-FEED;LANGUAGE=en:https://alice.example/f.xml"))
        val out = ArtifactBuilder.build(input(opts, emptyList(), shared))
        val bundle = String(out.files.first { it.path == "connections.vcf" }.bytes)
        assertEquals(shared.single().text, bundle)
        assertEquals(listOf("alice"), VCard.parseAll(bundle).map { DsiCard(it).fn.lowercase() })
        assertEquals("https://alice.example/f.xml", Opml.parse(String(out.files.first { it.path == "following.opml" }.bytes)).single().xmlUrl)
        // Nobody shared: the files are not produced at all (so a previous copy is removed by the diff).
        assertTrue(ArtifactBuilder.build(input(opts, emptyList(), emptyList())).paths().none { it == "connections.vcf" || it == "following.opml" })
    }

    @Test
    fun hostBuiltConnectionsSendTheRawCardsInstead() {
        val opts = PublishOptions.fromMap(ProviderKind.LOCAL_FOLDER, mapOf("build.connections" to "HOST", "build.following" to "NONE"))
        val out = ArtifactBuilder.build(input(opts, emptyList(), listOf(card("alice"))))
        assertEquals(listOf("sources/connections/alice-example.vcf"), out.files.filter { it.artifact == Artifact.SHARED_CARDS }.map { it.path })
        assertTrue(out.paths().none { it == "connections.vcf" })
    }

    @Test
    fun feedBuildHostForALocalFolderMeansSourcesOnly() {
        val opts = PublishOptions.fromMap(ProviderKind.LOCAL_FOLDER, mapOf("build.feed" to "HOST"))
        assertEquals(Build.HOST, opts.feed)
        val out = ArtifactBuilder.build(input(opts, listOf(post("p1", "First", "2026-11-18T10:00:00Z", image = null))))
        assertNotNull(out.files.firstOrNull { it.artifact == Artifact.SOURCES })
        assertTrue(out.paths().none { it == "feeds.rss" })
    }
}
