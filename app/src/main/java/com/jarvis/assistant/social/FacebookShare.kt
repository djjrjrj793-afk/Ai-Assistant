package com.jarvis.assistant.social

import java.net.IDN
import java.net.URI
import java.net.URLEncoder

/**
 * Facebook has no public API for posting on a user's behalf without app review + OAuth, so the
 * supported flow is the official share dialog: it opens with the link pre-filled and the *user*
 * reviews and taps Post. This helper only validates the link and builds that dialog URL.
 */
object FacebookShare {
    private const val SHARER = "https://www.facebook.com/sharer/sharer.php?u="
    private const val MAX_LINK = 1500

    /** Returns a normalized public http(s) link, or null if it is not safe/sensible to share. */
    fun validateLink(raw: String): String? {
        val link = raw.trim()
        if (link.isEmpty() || link.length > MAX_LINK || link.any { it.isWhitespace() || it.code < 0x20 }) return null
        val uri = try { URI(link) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.userInfo != null) return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        if (!isPublicHost(host)) return null
        return link
    }

    /** The official Facebook share dialog URL for [link], or null if the link is rejected. */
    fun shareDialogUrl(link: String): String? {
        val ok = validateLink(link) ?: return null
        return SHARER + URLEncoder.encode(ok, "UTF-8")
    }

    private fun isPublicHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) return false
        if (host.contains(':')) return false // IPv6 literals are never a normal public link
        val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(host)
        if (ipv4 != null) {
            val o = ipv4.groupValues.drop(1).map { it.toInt() }
            if (o.any { it > 255 }) return false
            return !(o[0] == 10 || o[0] == 127 || o[0] == 0 ||
                (o[0] == 169 && o[1] == 254) ||
                (o[0] == 172 && o[1] in 16..31) ||
                (o[0] == 192 && o[1] == 168))
        }
        if (!host.contains('.')) return false
        return try { IDN.toASCII(host).isNotEmpty() } catch (_: Exception) { false }
    }
}
