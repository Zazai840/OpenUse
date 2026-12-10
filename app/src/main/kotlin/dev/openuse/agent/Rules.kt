package dev.openuse.agent

import org.json.JSONObject

data class StandingRule(val kind: Sensitive, val who: String, val cap: Double? = null)

/**
 * The owner's rules file (filesDir/rules.json), re-read on every call so an edit applies at once.
 * allowedApps: packages where an agent may tap, type and swipe without asking.
 * allowedUrlSchemes: the only URL schemes an agent may open or type.
 * batchTimes: local clock times (HH:mm) when waiting inbox items notify the owner.
 * standing: narrow rules letting a send to a named contact, or a payment to a named payee
 * up to a cap, run without parking. Calls, deletes and log-ins can never have one.
 */
data class Rules(
    val allowedApps: Set<String> = emptySet(),
    val allowedUrlSchemes: Set<String> = setOf("https"),
    val batchTimes: List<String> = listOf("08:00", "18:00"),
    val standing: List<StandingRule> = emptyList(),
) {
    companion object {
        private val TIME = Regex("""([01]\d|2[0-3]):[0-5]\d""")

        // A malformed or out-of-scope rule is dropped: a rule that cannot be read must not widen what runs unasked.
        private fun standingRule(o: JSONObject?): StandingRule? {
            val kind = when (o?.optString("kind")?.lowercase()) { "send" -> Sensitive.SEND; "pay" -> Sensitive.PAY; else -> return null }
            val who = o.optString("who").trim().takeIf { it.isNotEmpty() } ?: return null
            val cap = o.optDouble("cap", Double.NaN)
            if (kind == Sensitive.PAY && !(cap > 0)) return null
            return StandingRule(kind, who, cap.takeIf { kind == Sensitive.PAY })
        }

        fun load(dir: java.io.File): Rules = parse(java.io.File(dir, "rules.json").takeIf { it.exists() }?.readText())

        /** A missing or unreadable file gives the strictest defaults, never a permissive fallback. */
        fun parse(json: String?): Rules {
            if (json.isNullOrBlank()) return Rules()
            return try {
                val o = JSONObject(json)
                val d = Rules()
                Rules(
                    allowedApps = o.optJSONArray("allowedApps")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: d.allowedApps,
                    allowedUrlSchemes = o.optJSONArray("allowedUrlSchemes")?.let { a -> (0 until a.length()).map { a.getString(it).lowercase() }.toSet() } ?: d.allowedUrlSchemes,
                    batchTimes = o.optJSONArray("batchTimes")?.let { a -> (0 until a.length()).map { a.getString(it) }.filter(TIME::matches) } ?: d.batchTimes,
                    standing = o.optJSONArray("standing")?.let { a -> (0 until a.length()).mapNotNull { standingRule(a.optJSONObject(it)) } } ?: d.standing,
                )
            } catch (_: Exception) {
                Rules()
            }
        }
    }
}
