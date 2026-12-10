package dev.openuse.agent

import org.json.JSONObject

/**
 * The owner's rules file (filesDir/rules.json), re-read on every call so an edit applies at once.
 * allowedApps: packages where an agent may tap, type and swipe without asking.
 * allowedUrlSchemes: the only URL schemes an agent may open or type.
 * askTimeoutSeconds: how long a pending approval waits before counting as Deny.
 */
data class Rules(
    val allowedApps: Set<String> = emptySet(),
    val allowedUrlSchemes: Set<String> = setOf("https"),
    val askTimeoutSeconds: Long = 60,
) {
    companion object {
        /** A missing or unreadable file gives the strictest defaults, never a permissive fallback. */
        fun parse(json: String?): Rules {
            if (json.isNullOrBlank()) return Rules()
            return try {
                val o = JSONObject(json)
                val d = Rules()
                Rules(
                    allowedApps = o.optJSONArray("allowedApps")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: d.allowedApps,
                    allowedUrlSchemes = o.optJSONArray("allowedUrlSchemes")?.let { a -> (0 until a.length()).map { a.getString(it).lowercase() }.toSet() } ?: d.allowedUrlSchemes,
                    askTimeoutSeconds = o.optLong("askTimeoutSeconds", d.askTimeoutSeconds).coerceIn(5, 600),
                )
            } catch (_: Exception) {
                Rules()
            }
        }
    }
}
