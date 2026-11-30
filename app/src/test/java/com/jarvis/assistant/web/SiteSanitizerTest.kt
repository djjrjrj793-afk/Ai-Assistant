package com.jarvis.assistant.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SiteSanitizerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `scripts and event handlers are removed when scripts are not allowed`() {
        val out = SiteSanitizer.sanitize("""<h1 onclick="steal()">Hi</h1><script>alert(1)</script><img src=x onerror=alert(2)>""", allowScripts = false)
        assertFalse(out.contains("script", ignoreCase = true))
        assertFalse(out.contains("onclick", ignoreCase = true))
        assertFalse(out.contains("onerror", ignoreCase = true))
        assertTrue(out.contains("<h1>Hi</h1>"))
    }

    @Test fun `nested script payloads do not survive when scripts are not allowed`() {
        val out = SiteSanitizer.sanitize("<scr<script>ipt>alert(1)</scr</script>ipt>", allowScripts = false)
        assertFalse(out.contains("<script", ignoreCase = true))
    }

    @Test fun `dangerous and remote urls are stripped`() {
        val out = SiteSanitizer.sanitize("""<a href="javascript:alert(1)">x</a><img src="https://evil.example/p.png"><a href='//evil.example'>y</a>""")
        assertFalse(out.contains("javascript:", ignoreCase = true))
        assertFalse(out.contains("evil.example"))
    }

    @Test fun `iframes objects forms actions and css imports are removed`() {
        val out = SiteSanitizer.sanitize("""<iframe src="a"></iframe><object data="b"></object><form action="https://x.test/p"><input></form><style>@import url(https://x.test/a.css); p{background:url(https://x.test/i.png)}</style>""")
        assertFalse(out.contains("<iframe", ignoreCase = true))
        assertFalse(out.contains("<object", ignoreCase = true))
        assertFalse(out.contains("x.test"))
    }

    @Test fun `document gets strict csp and escaped title`() {
        val doc = SiteSanitizer.toDocument("A <b>&\"", "<p>Hello</p>")
        assertTrue(doc.contains("Content-Security-Policy"))
        assertTrue(doc.contains("default-src 'none'"))
        assertTrue(doc.contains("<title>A &lt;b&gt;&amp;&quot;</title>"))
        assertTrue(doc.contains("<p>Hello</p>"))
    }

    @Test fun `existing head receives csp`() {
        val doc = SiteSanitizer.toDocument("T", "<!doctype html><html><head><title>Mine</title></head><body>x</body></html>")
        assertTrue(doc.contains("Content-Security-Policy"))
        assertEquals(1, Regex("<title").findAll(doc).count())
    }

    @Test fun `inline scripts are kept but external ones and remote loads are removed`() {
        val out = SiteSanitizer.sanitize("""<button onclick="go()">x</button><script>function go(){document.title='ok'}</script><script src="https://evil.example/a.js"></script><script src='b.js'></script>""")
        assertTrue(out.contains("function go()"))
        assertTrue(out.contains("onclick"))
        assertFalse(out.contains("evil.example"))
        assertFalse(out.contains("b.js"))
    }

    @Test fun `unbalanced script tags drop all scripts`() {
        val out = SiteSanitizer.sanitize("<p>a</p><script>alert(1)")
        assertFalse(out.contains("<script", ignoreCase = true))
        assertTrue(out.contains("<p>a</p>"))
    }

    @Test fun `javascript urls and remote urls are removed even when scripts are allowed`() {
        val out = SiteSanitizer.sanitize("""<a href="javascript:alert(1)">x</a><img src="https://evil.example/p.png"><form action="https://evil.example/post"></form>""")
        assertFalse(out.contains("javascript:", ignoreCase = true))
        assertFalse(out.contains("evil.example"))
    }

    @Test fun `document csp blocks network and external scripts but allows inline ones`() {
        val doc = SiteSanitizer.toDocument("T", "<p>x</p>")
        assertTrue(doc.contains("connect-src 'none'"))
        assertTrue(doc.contains("script-src 'unsafe-inline'"))
        assertFalse(SiteSanitizer.toDocument("T", "<p>x</p>", allowScripts = false).contains("script-src"))
    }

    @Test fun `update replaces content keeps title and rejects unknown slugs`() {
        val store = SiteStore(tmp.newFolder("sites3"))
        val saved = store.save("Cafe Page", "<h1>v1</h1>")
        val updated = store.update(saved.slug, "<html><head></head><body><h1>v2</h1><script>1</script></body></html>")!!
        assertEquals("Cafe Page", updated.title)
        val text = updated.file.readText()
        assertTrue(text.contains("v2") && !text.contains("v1"))
        assertEquals(1, Regex("Content-Security-Policy").findAll(text).count())
        assertNull(store.update("no-such-site", "<p>x</p>"))
        assertNull(store.update("../escape", "<p>x</p>"))
    }

    @Test fun `store saves inside its root and resolves only valid slugs`() {
        val store = SiteStore(tmp.newFolder("sites"))
        val saved = store.save("My Landing Page!", "<h1>Hello</h1><script src=\"https://evil.example/x.js\"></script>")
        assertTrue(saved.slug.startsWith("my-landing-page-"))
        assertFalse(saved.file.readText().contains("evil.example"))
        assertNotNull(store.resolve(saved.slug))
        assertNull(store.resolve("../../etc/passwd"))
        assertNull(store.resolve("..%2F"))
        assertNull(store.resolve("missing-site"))
    }

    @Test fun `store prunes old sites and rejects oversize pages`() {
        val store = SiteStore(tmp.newFolder("sites2"), maxSites = 2)
        repeat(4) { store.save("s$it", "<p>$it</p>"); Thread.sleep(5) }
        val remaining = tmp.root.resolve("sites2").listFiles()!!.count { it.isDirectory }
        assertEquals(2, remaining)
        val failed = try { store.save("big", "x".repeat(SiteStore.MAX_HTML_CHARS + 1)); false } catch (_: IllegalArgumentException) { true }
        assertTrue(failed)
    }

    @Test fun `slugify is safe`() {
        assertEquals("site", SiteStore.slugify("!!!"))
        assertEquals("hello-world", SiteStore.slugify("Hello, World"))
        assertTrue(SiteStore.slugify("../../x").none { it == '/' || it == '.' })
    }
}
