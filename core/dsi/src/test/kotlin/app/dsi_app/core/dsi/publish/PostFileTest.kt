package app.dsi_app.core.dsi.publish

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostFileTest {
    @Test
    fun pathFollowsTemplateLayout() {
        assertEquals("feeds/2026/11/18-hello-dsi.md", PostFile.path("2026-11-18T10:00:00Z", "Hello DSI!"))
        assertEquals("2026-11-18-hello-dsi", PostFile.id("2026-11-18T10:00:00Z", "Hello DSI!"))
        assertEquals("post", PostFile.slug("???"))
    }

    @Test
    fun renderMatchesPlanExample() {
        val text = PostFile.render(PostContent("Hello DSI", "2026-11-18T10:00:00Z", "First post from the app.", image = "https://alice.github.io/dsi/images/hello.jpg"))
        assertEquals(
            "---\nid: 2026-11-18-hello-dsi\ntitle: Hello DSI\ndate: 2026-11-18T10:00:00Z\n" +
                "link: {{ gh_repo_source_base_url }}/{{ file_path }}\nimage: \"https://alice.github.io/dsi/images/hello.jpg\"\n" +
                "use_html_content: false\n---\nFirst post from the app.\n",
            text,
        )
    }

    @Test
    fun roundTripKeepsAwkwardTitlesAndBodies() {
        val c = PostContent("Notes: \"quotes\" & #tags", "2026-11-18T10:00:00Z", "Line 1\n\n- a\n- b\n\n---\nnot front matter", useHtml = true)
        val back = assertNotNull(PostFile.parse(PostFile.render(c)))
        assertEquals(c.title, back.title)
        assertEquals(c.body, back.body)
        assertTrue(back.useHtml)
        assertEquals(c.dateIso, back.dateIso)
    }

    @Test
    fun backslashesAndAmbiguousYamlScalarsRoundTrip() {
        val titles = listOf(
            "a\\nb", "a\\\\b", "trailing\\", "Yes", "No", "On", "Off", "Null", "~", "2026-11-18", "1_000", "0x1F",
            "- Notes", "? what", "tab\there", "line\nbreak",
        )
        for (t in titles) {
            val back = assertNotNull(PostFile.parse(PostFile.render(PostContent(t, "2026-11-18T10:00:00Z", "b"))))
            assertEquals(t, back.title, "title: $t")
        }
    }

    @Test
    fun ambiguousTitlesAreQuotedInTheFrontMatter() {
        for (t in listOf("Yes", "On", "~", "2026-11-18", "1_000", "- Notes", "? what")) {
            assertTrue(PostFile.render(PostContent(t, "2026-11-18T10:00:00Z", "b")).contains("title: \""), t)
        }
    }

    @Test
    fun parseRejectsFilesWithoutFrontMatter() = assertNull(PostFile.parse("just text"))
}

class PostFileFeedImportTest {
    @Test
    fun dateFromFeedUsesPubDateAndFallsBackToNow() {
        assertEquals("2026-11-18T10:00:00Z", PostFile.dateFromFeed("Wed, 18 Nov 2026 10:00:00 +0000", 0))
        assertEquals("2026-11-18T09:00:00Z", PostFile.dateFromFeed("Wed, 18 Nov 2026 10:00:00 +0100", 0))
        assertEquals("1970-01-01T00:00:00Z", PostFile.dateFromFeed("not a date", 0))
        assertEquals("2026-11-19T00:00:00Z", PostFile.dateFromFeed("", 1_795_046_400_000))
    }

    @Test
    fun shortIdKeepsSimpleGuidsAndHashesTheRest() {
        assertEquals("ab12cd", PostFile.shortIdOf("ab12cd"))
        val h = PostFile.shortIdOf("https://alice.example/posts/1")
        assertTrue(h.length in 1..6)
        assertEquals(h, PostFile.shortIdOf("https://alice.example/posts/1"))
        assertTrue(Regex("[0-9a-f]+").matches(h))
    }

    @Test
    fun syncConflictCopiesAreRecognised() {
        assertTrue(PostFile.isSyncConflict("posts/2026/11/18-a.sync-conflict-20261118-ab.md"))
        assertTrue(PostFile.isSyncConflict("posts/2026/11/18-a (Conflicted Copy).md"))
        assertTrue(!PostFile.isSyncConflict("posts/2026/11/18-a-ab12cd.md"))
    }
}

class PostFileLocalTest {
    private val c = PostContent("Hello DSI", "2026-11-18T10:00:00Z", "Body", image = "assets/images/a.jpg", signature = "abcd", keyId = "KEY==", draft = false)

    @Test
    fun localCopyKeepsSignatureButTheHostCopyNeverDoes() {
        val local = PostFile.render(c, local = true)
        assertTrue(local.contains("signature: abcd") && local.contains("key_id: "))
        val sent = PostFile.render(c)
        assertTrue(!sent.contains("signature") && !sent.contains("key_id") && !sent.contains("draft"))
        val back = assertNotNull(PostFile.parse(local))
        assertEquals("abcd", back.signature)
        assertEquals("KEY==", back.keyId)
    }

    @Test
    fun draftFlagRoundTripsLocallyAndLocalPathIsUnique() {
        assertTrue(assertNotNull(PostFile.parse(PostFile.render(c.copy(draft = true), local = true))).draft)
        assertEquals("posts/2026/11/18-hello-dsi-ab12cd.md", PostFile.localPath("2026-11-18T10:00:00Z", "Hello DSI", "ab12cd"))
    }

    @Test
    fun parseRejectsMissingOrUnreadableDatesAndNormalisesDateOnly() {
        assertNull(PostFile.parse("---\ntitle: A\n---\nbody\n"))
        assertNull(PostFile.parse("---\ntitle: A\ndate: someday\n---\nbody\n"))
        assertEquals("2026-11-18T00:00:00Z", PostFile.parse("---\ntitle: A\ndate: 2026-11-18\n---\nbody\n")?.dateIso)
    }
}
