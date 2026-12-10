package dev.openuse.agent

enum class Sensitive { PAY, SEND, DELETE, CALL, LOGIN }

/** Where a tap or typed text would land: the window's package and every label on the target. */
data class Target(val pkg: String?, val labels: List<String>, val isPassword: Boolean = false)

data class GateRequest(
    val tool: String,
    val target: Target? = null,
    val foreground: String? = null,
    val text: String? = null,
    val url: String? = null,
)

sealed interface Verdict {
    object Allow : Verdict
    data class Ask(val reason: String) : Verdict
    data class Refuse(val reason: String) : Verdict
}

/** Every tool call passes Gate.decide; nothing reaches the phone without its verdict. */
object Gate {
    private val READ = setOf("observe_screen", "screenshot", "list_apps", "read_notifications")
    private val NAVIGATE = setOf("back", "home", "open_app")
    private val MIDDLE = setOf("tap", "type", "swipe")

    // Windows the agent must not act in: answering its own approval would defeat the gate.
    private val PROTECTED_WINDOWS = setOf("com.android.systemui", "dev.openuse.agent")

    private val SENSITIVE = listOf(
        Sensitive.PAY to Regex("""\b(pay|payment|buy|purchase|checkout|check out|place order|order now|subscribe|donate|transfer|tip)\b"""),
        Sensitive.SEND to Regex("""\b(send|post|publish|reply|forward|submit)\b"""),
        Sensitive.DELETE to Regex("""\b(delete|remove|erase|uninstall|reset|wipe)\b"""),
        Sensitive.CALL to Regex("""\b(call|dial|ring)\b"""),
        Sensitive.LOGIN to Regex("""\b(log ?in|log ?on|sign ?in|password|passcode)\b"""),
    )
    private val SCHEME = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*):""")
    private val USSD = Regex("""^[*#][0-9*#]*#$""")

    /** Lowercases and turns ids like com.app:id/btn_sendMessage into words so \b matches. */
    internal fun words(label: String): String =
        label.substringAfterLast('/').replace(Regex("""([a-z])([A-Z])"""), "$1 $2").replace(Regex("""[_\-.:]"""), " ").lowercase()

    fun classify(target: Target?): Sensitive? {
        if (target == null) return null
        if (target.isPassword) return Sensitive.LOGIN
        val text = target.labels.joinToString(" | ") { words(it) }
        return SENSITIVE.firstOrNull { it.second.containsMatchIn(text) }?.first
    }

    fun decide(req: GateRequest, rules: Rules): Verdict {
        val tool = req.tool
        if (tool !in READ && tool !in NAVIGATE && tool !in MIDDLE) return Verdict.Refuse("unknown tool")

        val urls = listOfNotNull(req.url, req.text?.takeIf { looksLikeUrl(it) })
        for (u in urls) urlRefusal(u, rules)?.let { return Verdict.Refuse(it) }

        if (tool in READ || tool in NAVIGATE) return Verdict.Allow

        val pkg = req.target?.pkg ?: req.foreground
        if (pkg == null) return Verdict.Refuse("no app window to act in")
        if (pkg in PROTECTED_WINDOWS) return Verdict.Refuse("agents cannot act in $pkg")

        classify(req.target)?.let { return Verdict.Ask("${it.name.lowercase()} action in $pkg") }
        return if (pkg in rules.allowedApps) Verdict.Allow else Verdict.Ask("$pkg is not on your allowed list")
    }

    private fun looksLikeUrl(s: String): Boolean = s.trim().let { SCHEME.containsMatchIn(it) && !it.contains(' ') || USSD.matches(it) }

    private fun urlRefusal(raw: String, rules: Rules): String? {
        val s = raw.trim()
        if (USSD.matches(s)) return "USSD code refused"
        val scheme = SCHEME.find(s)?.groupValues?.get(1)?.lowercase() ?: return "URL has no scheme"
        return if (scheme in rules.allowedUrlSchemes) null else "URL scheme $scheme: is not on your allowed list"
    }
}
