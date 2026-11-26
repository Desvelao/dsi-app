package app.dsi_app.core.dsi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UrlNormalizerTest {
    @Test
    fun lowercasesSchemeAndHostAndDropsDefaultPortAndDot() {
        assertEquals("https://alice.example.org/Alice.vcf", UrlNormalizer.normalize("HTTPS://Alice.Example.ORG.:443/Alice.vcf"))
    }

    @Test
    fun keepsNonDefaultPortPathAndQuery() {
        assertEquals("http://h.example:8080/a?b=1", UrlNormalizer.normalize("http://H.example:8080/a?b=1"))
    }

    @Test
    fun pathCaseMatters() = assertFalse(UrlNormalizer.sameIdentity("https://a.org/X.vcf", "https://a.org/x.vcf"))

    @Test
    fun sameIdentityIgnoresHostNoise() = assertTrue(UrlNormalizer.sameIdentity("https://A.org:443/x.vcf", "https://a.org/x.vcf"))

    @Test
    fun slugUsesHost() = assertEquals("alice-example-org", UrlNormalizer.slug("https://alice.example.org/alice.vcf"))

    @Test
    fun nameSlugIsAsciiAndNeverEmpty() {
        assertEquals("alice-martin", UrlNormalizer.nameSlug("Alice Mart\u00edn"))
        assertEquals("contact", UrlNormalizer.nameSlug("???"))
    }

    @Test
    fun ipv6DefaultPortIsDropped() {
        assertTrue(UrlNormalizer.sameIdentity("https://[::1]:443/x.vcf", "https://[::1]/x.vcf"))
        assertEquals("https://[::1]:8443/x.vcf", UrlNormalizer.normalize("https://[::1]:8443/x.vcf"))
    }

    @Test
    fun slugOfIpv6HostKeepsAllGroups() {
        assertEquals("2001-db8-1", UrlNormalizer.slug("https://[2001:db8::1]:8443/a.vcf"))
        assertFalse(UrlNormalizer.slug("https://[2001:db8::1]/a.vcf") == UrlNormalizer.slug("https://[2001:db8::2]/a.vcf"))
    }

    @Test
    fun emptyPathEqualsRootForHttp() {
        assertTrue(UrlNormalizer.sameIdentity("https://example.org", "https://example.org/"))
        assertTrue(UrlNormalizer.sameIdentity("http://example.org?x=1", "http://example.org/?x=1"))
    }
}
