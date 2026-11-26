package app.dsi_app.core.dsi.publish

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.VCard
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiffTest {
    private fun file(path: String, text: String, a: Artifact = Artifact.FEED) = DesiredFile(path, text.toByteArray(), a)

    @Test
    fun newChangedAndUnchangedFiles() {
        val same = file("feeds.rss", "x")
        val manifest = mapOf("feeds.rss" to Sent(same.hash, "v1"), "me.vcf" to Sent(file("me.vcf", "old").hash, "v1"))
        val cs = Diff.compute(
            listOf(same, file("me.vcf", "new", Artifact.PROFILE), file("assets/images/a.jpg", "img", Artifact.ASSETS)),
            manifest, mapOf("feeds.rss" to "v1", "me.vcf" to "v1"),
        )
        assertEquals(listOf("me.vcf", "assets/images/a.jpg"), cs.puts.map { it.path })
        assertTrue(cs.deletes.isEmpty() && cs.conflicts.isEmpty())
    }

    @Test
    fun hostChangedUnderUsIsAConflictNotAnOverwrite() {
        val d = file("feeds.rss", "new")
        val cs = Diff.compute(listOf(d), mapOf("feeds.rss" to Sent("old", "v1")), mapOf("feeds.rss" to "v2"))
        assertEquals(listOf("feeds.rss"), cs.conflicts)
        assertTrue(cs.puts.isEmpty())
    }

    @Test
    fun providersWithoutVersionsStillDetectChangesByHash() {
        val d = file("feeds.rss", "new")
        val cs = Diff.compute(listOf(d), mapOf("feeds.rss" to Sent("old", null)), mapOf("feeds.rss" to null))
        assertEquals(listOf("feeds.rss"), cs.puts.map { it.path })
        assertTrue(Diff.compute(listOf(d), mapOf("feeds.rss" to Sent(d.hash, null)), mapOf("feeds.rss" to null)).isEmpty)
    }

    @Test
    fun deletedRemotelyIsRecreatedAndOnlyOwnedPathsAreRemoved() {
        val d = file("feeds.rss", "x")
        val cs = Diff.compute(listOf(d), mapOf("feeds.rss" to Sent(d.hash, "v1"), "old.md" to Sent("h", "v1")), mapOf("old.md" to "v1", "foreign.txt" to "v9"))
        assertEquals(listOf("feeds.rss"), cs.puts.map { it.path }) // gone from the host: sent again
        assertEquals(listOf("old.md"), cs.deletes) // foreign.txt was never ours
    }
}

class PublishOptionsTest {
    @Test
    fun droppedPathEditedOnTheHostIsAConflictNotADelete() {
        val manifest = mapOf("a.md" to Sent("h", "v1"), "b.md" to Sent("h", "v1"), "c.md" to Sent("h", null))
        val cs = Diff.compute(emptyList(), manifest, mapOf("a.md" to "v1", "b.md" to "v2", "c.md" to "x"))
        assertEquals(listOf("a.md", "c.md"), cs.deletes)
        assertEquals(listOf("b.md"), cs.conflicts)
    }

    @Test
    fun defaultsPerKind() {
        assertEquals(Build.HOST, PublishOptions.defaults(ProviderKind.GIT_HOST).feed)
        assertEquals(Build.DEVICE, PublishOptions.defaults(ProviderKind.FILE_HOST).feed)
        assertEquals(Build.NONE, PublishOptions.defaults(ProviderKind.LOCAL_FOLDER).connections)
    }

    @Test
    fun hostBuiltFeedSendsSourcesDeviceBuiltSendsTheFeed() {
        val host = PublishOptions.defaults(ProviderKind.GIT_HOST)
        assertEquals(setOf(Artifact.SOURCES, Artifact.ASSETS, Artifact.PROFILE), host.accepted())
        val device = PublishOptions.defaults(ProviderKind.FILE_HOST)
        assertEquals(setOf(Artifact.FEED, Artifact.ASSETS, Artifact.PROFILE), device.accepted())
        assertEquals(PublishOptions.Signing.DEVICE, device.signing)
        assertEquals(PublishOptions.Signing.NONE, host.signing)
    }

    @Test
    fun noneSendsNothingForTheFeedAndSourceCopyIsOptIn() {
        val none = PublishOptions.fromMap(ProviderKind.FILE_HOST, mapOf("build.feed" to "NONE"))
        assertTrue(none.accepted().isEmpty())
        assertEquals(setOf(Artifact.SOURCES), none.copy(sourceCopy = true).accepted())
        assertFalse(PublishOptions.defaults(ProviderKind.FILE_HOST).accepted().contains(Artifact.SOURCES))
    }

    @Test
    fun connectionsAndFollowingFollowTheirBuildLocation() {
        val o = PublishOptions.fromMap(ProviderKind.LOCAL_FOLDER, mapOf("build.connections" to "DEVICE", "build.following" to "HOST"))
        assertTrue(Artifact.CONNECTIONS in o.accepted())
        assertTrue(Artifact.SHARED_CARDS in o.accepted())
        assertFalse(Artifact.FOLLOWING in o.accepted())
    }

    @Test
    fun valuesNotAllowedForTheKindFallBackToDefaults() {
        // GitHub cannot build connections on the host, and a file host cannot build the feed on the host.
        assertEquals(Build.NONE, PublishOptions.fromMap(ProviderKind.GIT_HOST, mapOf("build.connections" to "HOST")).connections)
        assertEquals(Build.DEVICE, PublishOptions.fromMap(ProviderKind.FILE_HOST, mapOf("build.feed" to "HOST")).feed)
        assertEquals(Build.DEVICE, PublishOptions.fromMap(ProviderKind.FILE_HOST, mapOf("build.feed" to "garbage")).feed)
    }

    @Test
    fun roundTripsThroughAMap() {
        val o = PublishOptions(ProviderKind.LOCAL_FOLDER, Build.HOST, Build.DEVICE, Build.NONE, sourceCopy = true, sign = false)
        assertEquals(o, PublishOptions.fromMap(ProviderKind.LOCAL_FOLDER, o.toMap()))
    }
}

class OpmlAndConnectionsTest {
    private fun card(fn: String, vararg extra: String) =
        DsiCard.parse((listOf("BEGIN:VCARD", "VERSION:4.0", "FN:$fn", "SOURCE:https://${fn.lowercase()}.example/$fn.vcf") + extra + "END:VCARD").joinToString("\r\n") + "\r\n")

    @Test
    fun opmlRoundTripsFeedsLanguageAndTags() {
        val a = card("Alice", "X-FEED;LANGUAGE=en-US;TAGS=nature,art:https://alice.example/f.xml", "X-FEED:https://alice.example/g.xml")
        val b = card("Bob & Co")
        val xml = Opml.build("Following <me>", Opml.outlinesOf(listOf(a, b)))
        val back = Opml.parse(xml)
        assertEquals(2, back.size) // Bob has no feed
        assertEquals(Outline("Alice", "https://alice.example/f.xml", "https://alice.example/Alice.vcf", "en-US", listOf("nature", "art")), back[0])
        assertNull(back[1].language)
        assertTrue(xml.contains("<opml version=\"2.0\">") && xml.contains("Following &lt;me&gt;"))
    }

    @Test
    fun opmlParseReadsNestedFolderOutlinesAndLowercaseXmlurl() {
        val xml = "<opml version=\"2.0\"><body><outline text=\"Tech\"><outline text=\"A\" xmlurl=\"https://a/f.xml\" category=\"x\"/>" +
            "<outline text=\"Deep\"><outline text=\"B\" xmlUrl=\"https://b/f.xml\"/></outline></outline></body></opml>"
        val back = Opml.parse(xml)
        assertEquals(listOf("https://a/f.xml", "https://b/f.xml"), back.map { it.xmlUrl })
        assertEquals(listOf("x", "Tech"), back[0].tags)
        assertEquals(listOf("Tech", "Deep"), back[1].tags)
    }

    @Test
    fun connectionsBundleKeepsCardsByteForByte() {
        val a = card("Alice", "X-ODD;A=1:keep")
        val b = card("Bob")
        val bundle = a.vcard.serialize() + b.vcard.serialize()
        val back = VCard.parseAll(bundle)
        assertEquals(listOf("Alice", "Bob"), back.map { DsiCard(it).fn })
        assertEquals(bundle, back.joinToString("") { it.serialize() })
    }
}

class KeyBackupTest {
    private val seed = ByteArray(32) { (it * 7 + 1).toByte() }
    private val fast = 1_000

    @Test
    fun roundTripWithThePassphrase() {
        val blob = KeyBackup.encrypt(seed, "correct horse".toCharArray(), fast)
        assertContentEquals(seed, KeyBackup.decrypt(blob, "correct horse".toCharArray()))
    }

    @Test
    fun wrongPassphraseAndCorruptionAreRejected() {
        val blob = KeyBackup.encrypt(seed, "pw".toCharArray(), fast)
        assertNull(KeyBackup.decrypt(blob, "other".toCharArray()))
        assertNull(KeyBackup.decrypt(blob.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }, "pw".toCharArray()))
        assertNull(KeyBackup.decrypt(blob.copyOf().also { it[6] = (it[6].toInt() xor 1).toByte() }, "pw".toCharArray())) // header is authenticated
        assertNull(KeyBackup.decrypt(byteArrayOf(1, 2, 3), "pw".toCharArray()))
    }

    @Test
    fun textFormCarriesTheBlobForTheQrCode() {
        val blob = KeyBackup.encrypt(seed, "pw".toCharArray(), fast)
        val text = KeyBackup.toText(blob)
        assertTrue(text.startsWith("dsikey1:"))
        assertContentEquals(blob, KeyBackup.fromText("  $text\n"))
        assertNull(KeyBackup.fromText("nonsense"))
        assertNotNull(KeyBackup.decrypt(KeyBackup.fromText(text)!!, "pw".toCharArray()))
    }

    @Test
    fun twoBackupsOfTheSameKeyDiffer() {
        assertFalse(KeyBackup.encrypt(seed, "pw".toCharArray(), fast).contentEquals(KeyBackup.encrypt(seed, "pw".toCharArray(), fast)))
    }
}
