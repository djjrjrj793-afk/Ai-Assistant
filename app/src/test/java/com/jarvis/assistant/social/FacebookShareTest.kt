package com.jarvis.assistant.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FacebookShareTest {
    @Test fun `public https links are accepted and encoded into the official dialog`() {
        assertEquals(
            "https://www.facebook.com/sharer/sharer.php?u=https%3A%2F%2Fexample.com%2Fa%3Fb%3D1",
            FacebookShare.shareDialogUrl("https://example.com/a?b=1")
        )
        assertNotNull(FacebookShare.validateLink("http://example.org"))
    }

    @Test fun `non web schemes are rejected`() {
        assertNull(FacebookShare.validateLink("javascript:alert(1)"))
        assertNull(FacebookShare.validateLink("file:///sdcard/secret.txt"))
        assertNull(FacebookShare.validateLink("content://contacts/people"))
        assertNull(FacebookShare.validateLink("intent://x#Intent;end"))
    }

    @Test fun `local and private hosts are rejected`() {
        for (u in listOf("http://localhost/x", "http://127.0.0.1/", "http://192.168.1.5/", "http://10.0.0.2/", "http://172.20.1.1/", "http://169.254.1.1/", "http://[::1]/", "http://intranet/"))
            assertNull(u, FacebookShare.validateLink(u))
    }

    @Test fun `credentials, whitespace and oversize links are rejected`() {
        assertNull(FacebookShare.validateLink("https://user:pw@example.com/"))
        assertNull(FacebookShare.validateLink("https://exa mple.com/"))
        assertNull(FacebookShare.validateLink("https://example.com/" + "a".repeat(1600)))
        assertNull(FacebookShare.validateLink(""))
    }
}
