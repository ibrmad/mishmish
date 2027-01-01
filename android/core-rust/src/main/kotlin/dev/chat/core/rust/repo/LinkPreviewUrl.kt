package dev.chat.core.rust.repo

import java.net.URI
import java.util.Locale

/**
 * Shared canonicalizer for privacy-safe `https://` link preview cache keys.
 * Strips `#fragment` secrets (never sent to the homeserver), lowercases scheme/host,
 * and normalizes bare origins (`https://mishmi.sh` -> `https://mishmi.sh/`).
 */
object LinkPreviewUrl {
    private const val MAX_URL_LEN = 2_048

    fun canonicalize(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LEN) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        val withoutFragment = trimmed.substringBefore('#')
        val uri = try {
            URI(withoutFragment)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "https") return null
        if (!uri.rawUserInfo.isNullOrEmpty()) return null
        val host = uri.host?.trim()?.lowercase(Locale.US)?.trimEnd('.') ?: return null
        if (host.isEmpty() || !host.contains('.')) return null
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        val rawPath = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "https://$host$port$rawPath$query"
    }
}
