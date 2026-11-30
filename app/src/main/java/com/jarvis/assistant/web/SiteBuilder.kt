package com.jarvis.assistant.web

import java.io.File

/**
 * Sanitizer for model-written pages. Generated pages may contain inline JavaScript (it runs only inside
 * the sandboxed preview: no network, no files, no native bridge, no navigation). What is stripped is
 * everything that could reach outside the page: external scripts/styles/images, frames, objects, forms
 * that post elsewhere, javascript:/remote URLs and CSS imports.
 */
object SiteSanitizer {
    private const val BASE_CSP = "default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; " +
        "base-uri 'none'; form-action 'none'; connect-src 'none'"
    const val CSP_NO_SCRIPT = BASE_CSP
    const val CSP = "$BASE_CSP; script-src 'unsafe-inline'"

    private val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

    private val anyScriptBlock = Regex("<\\s*script\\b.*?<\\s*/\\s*script\\s*>", opts)
    private val externalScriptBlock = Regex("<\\s*script\\b[^>]*\\bsrc\\s*=[^>]*>.*?<\\s*/\\s*script\\s*>", opts)
    private val danglingScript = Regex("<\\s*/?\\s*script\\b[^>]*>?", opts)
    private val scriptOpen = Regex("<\\s*script\\b", RegexOption.IGNORE_CASE)
    private val scriptClose = Regex("<\\s*/\\s*script\\s*>", RegexOption.IGNORE_CASE)
    private val blockedTags = Regex(
        "<\\s*/?\\s*(iframe|frame|frameset|object|embed|applet|base|link|meta|noscript|template)\\b[^>]*>?", opts
    )
    private val eventHandlers = Regex("""\s+on[a-z0-9_-]+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)""", opts)
    private val formAction = Regex("""\s+(formaction|action)\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)""", opts)
    private val dangerousUrlAttr = Regex(
        """\s+(href|src|xlink:href|srcset|poster|data)\s*=\s*("\s*(javascript|vbscript|data:text/html|https?:|//)[^"]*"|'\s*(javascript|vbscript|data:text/html|https?:|//)[^']*')""", opts
    )
    private val cssImport = Regex("@import[^;]*;?", opts)
    private val cssRemoteUrl = Regex("url\\(\\s*['\"]?\\s*(https?:|//|javascript:)[^)]*\\)", opts)
    private val cssExpression = Regex("expression\\s*\\([^)]*\\)", opts)

    fun sanitize(html: String, allowScripts: Boolean = true): String {
        var current = html
        // Repeat until stable so nested payloads such as "<scr<script>ipt>" cannot survive one pass.
        repeat(6) {
            var next = current
            next = if (allowScripts) {
                // Keep well-formed inline scripts; drop external ones. Unbalanced script tags => drop all scripts.
                val stripped = next.replace(externalScriptBlock, "")
                if (scriptOpen.findAll(stripped).count() != scriptClose.findAll(stripped).count())
                    stripped.replace(anyScriptBlock, "").replace(danglingScript, "")
                else stripped
            } else {
                next.replace(anyScriptBlock, "").replace(danglingScript, "")
            }
            next = next.replace(blockedTags, "")
            if (!allowScripts) next = next.replace(eventHandlers, "")
            next = next
                .replace(formAction, "")
                .replace(dangerousUrlAttr, "")
                .replace(cssImport, "")
                .replace(cssRemoteUrl, "none")
                .replace(cssExpression, "")
            if (next == current) return current
            current = next
        }
        return current
    }

    /** Sanitizes, then guarantees a complete document that carries our strict CSP and charset. */
    fun toDocument(title: String, html: String, allowScripts: Boolean = true): String {
        val body = sanitize(html, allowScripts)
        val safeTitle = escape(title)
        val csp = if (allowScripts) CSP else CSP_NO_SCRIPT
        val head = "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"$csp\">"
        val headOpen = Regex("<head\\b[^>]*>", RegexOption.IGNORE_CASE).find(body)
        return when {
            headOpen != null -> {
                val withHead = body.replaceRange(headOpen.range.last + 1, headOpen.range.last + 1, head)
                if (Regex("<title\\b", RegexOption.IGNORE_CASE).containsMatchIn(withHead)) withHead
                else withHead.replaceFirst(Regex("</head\\s*>", RegexOption.IGNORE_CASE), "<title>$safeTitle</title></head>")
            }
            Regex("<html\\b[^>]*>", RegexOption.IGNORE_CASE).containsMatchIn(body) ->
                body.replaceFirst(Regex("<html\\b[^>]*>", RegexOption.IGNORE_CASE), "<html><head>$head<title>$safeTitle</title></head>")
            else -> "<!doctype html><html><head>$head<title>$safeTitle</title></head><body>$body</body></html>"
        }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

data class SavedSite(val slug: String, val title: String, val file: File)

/** Stores generated pages under a private app directory. Paths are derived, never taken from input. */
class SiteStore(private val root: File, private val maxSites: Int = 20) {

    fun save(title: String, html: String): SavedSite {
        val cleanTitle = title.trim().take(80).ifBlank { "Website" }
        require(html.length <= MAX_HTML_CHARS) { "Page is too large." }
        val slug = slugify(cleanTitle) + "-" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        root.mkdirs()
        val dir = File(root, slug)
        check(isInsideRoot(dir)) { "Invalid site path." }
        dir.mkdirs()
        val file = File(dir, "index.html")
        file.writeText(SiteSanitizer.toDocument(cleanTitle, html), Charsets.UTF_8)
        prune()
        return SavedSite(slug, cleanTitle, file)
    }

    /** Replaces an existing page (edit / regenerate). Returns null if [slug] does not exist. */
    fun update(slug: String, html: String): SavedSite? {
        require(html.length <= MAX_HTML_CHARS) { "Page is too large." }
        val file = resolve(slug) ?: return null
        val title = titleOf(file.readText(Charsets.UTF_8)) ?: "Website"
        file.writeText(SiteSanitizer.toDocument(title, html), Charsets.UTF_8)
        file.setLastModified(System.currentTimeMillis())
        return SavedSite(slug, title, file)
    }

    /** Resolves a slug to its page, or null if the slug is malformed, escapes the store, or is missing. */
    fun resolve(slug: String): File? {
        if (!SLUG.matches(slug)) return null
        val file = File(File(root, slug), "index.html")
        return if (isInsideRoot(file) && file.isFile) file else null
    }

    private fun titleOf(doc: String): String? =
        Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(doc)?.groupValues?.get(1)?.trim()?.take(80)
            ?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")?.replace("&amp;", "&")
            ?.takeIf { it.isNotBlank() }

    private fun prune() {
        val dirs = root.listFiles { f -> f.isDirectory && SLUG.matches(f.name) }?.sortedBy { it.lastModified() } ?: return
        dirs.dropLast(maxSites).forEach { it.deleteRecursively() }
    }

    private fun isInsideRoot(f: File): Boolean =
        f.canonicalPath.startsWith(root.canonicalPath + File.separator)

    companion object {
        const val MAX_HTML_CHARS = 200_000
        val SLUG = Regex("^[a-z0-9][a-z0-9-]{0,80}$")

        fun slugify(title: String): String {
            val s = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-')
            return s.ifEmpty { "site" }
        }
    }
}
