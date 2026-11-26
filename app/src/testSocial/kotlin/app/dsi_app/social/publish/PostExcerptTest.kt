package app.dsi_app.social.publish

import org.junit.Assert.assertEquals
import org.junit.Test

class PostExcerptTest {
    @Test fun stripsMarkupAndCollapsesWhitespace() {
        assertEquals("Title Hello bold world link", postExcerpt("# Title\n\nHello **bold** _world_ [link](https://x.org)"))
    }

    @Test fun dropsHtmlTagsAndLimitsLength() {
        assertEquals("a b", postExcerpt("<p>a</p><p>b</p>"))
        assertEquals(200, postExcerpt("x".repeat(500)).length)
    }
}
