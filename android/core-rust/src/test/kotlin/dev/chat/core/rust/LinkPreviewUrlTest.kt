package dev.chat.core.rust

import dev.chat.core.rust.repo.LinkPreviewUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPreviewUrlTest {

    @Test
    fun canonicalizesSchemeHostOriginPathAndStripsFragments() {
        assertEquals(
            "https://mishmi.sh/",
            LinkPreviewUrl.canonicalize("HTTPS://Mishmi.sh"),
        )
        assertEquals(
            "https://mishmi.sh/",
            LinkPreviewUrl.canonicalize("https://mishmi.sh/#secret-key"),
        )
        assertEquals(
            "https://example.org/doc?a=1",
            LinkPreviewUrl.canonicalize("https://Example.ORG/doc?a=1#frag"),
        )
    }

    @Test
    fun rejectsNonHttpsCredentialsAndMalformedUrls() {
        assertNull(LinkPreviewUrl.canonicalize("http://mishmi.sh"))
        assertNull(LinkPreviewUrl.canonicalize("https://user:pass@mishmi.sh/"))
        assertNull(LinkPreviewUrl.canonicalize("https://localhost/test"))
        assertNull(LinkPreviewUrl.canonicalize("javascript:alert(1)"))
    }
}
