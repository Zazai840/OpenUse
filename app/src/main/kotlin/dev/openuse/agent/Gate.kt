package dev.openuse.agent

enum class Sensitive { PAY, SEND, DELETE, CALL, LOGIN }

/** Where a tap or typed text would land: the window's package, every label on the target and, for a field, its current text. */
data class Target(val pkg: String?, val labels: List<String>, val isPassword: Boolean = false, val current: String = "")

data class GateRequest(
    val tool: String,
    val target: Target? = null,
    val foreground: String? = null,
    val text: String? = null,
    val url: String? = null,
    /** observe() text, read only when a standing rule could apply. */
    val screen: String? = null,
    /** True when the notification being answered belongs to a group chat, whose title is a name anyone can set. */
    val group: Boolean = false,
    /** True when the calendar event would have guests, who an add, move or delete would notify. */
    val guests: Boolean = false,
)

sealed interface Verdict {
    object Allow : Verdict
    data class Ask(val reason: String) : Verdict
    /** Runs without asking because one of the owner's standing rules covers it exactly. */
    data class Standing(val rule: String) : Verdict
    data class Refuse(val reason: String) : Verdict
}

/** Every tool call passes Gate.decide; nothing reaches the phone without its verdict. */
object Gate {
    private val READ = setOf("observe_screen", "screenshot", "list_apps", "read_notifications", "find_contact", "calendar_events")
    // Bookkeeping with the owner's inbox; they never touch the phone.
    private val INBOX = setOf("record_done", "check_approval")
    private const val REPLY = "reply_notification"
    // Done at once and shown to the owner with Undo, unless guests would be told.
    private val DONE_THEN_SHOWN = setOf("calendar_add", "calendar_move", "set_alarm", "set_timer", "cancel_alarm")
    private const val DELETE_EVENT = "calendar_delete"
    private val NAVIGATE = setOf("back", "home", "open_app")
    private val MIDDLE = setOf("tap", "type", "swipe")

    // Windows the agent must not act in: answering its own approval would defeat the gate.
    private val PROTECTED_WINDOWS = setOf("com.android.systemui", "dev.openuse.agent")

    private val SENSITIVE = listOf(
        Sensitive.PAY to Regex("""\b(pay|payment|buy|purchase|checkout|check out|order|book|reserve|subscribe|donate|transfer|tip)\b"""),
        Sensitive.SEND to Regex("""\b(send|post|publish|reply|forward|submit)\b"""),
        Sensitive.DELETE to Regex("""\b(delete|remove|erase|uninstall|reset|wipe|trash|discard)\b"""),
        Sensitive.CALL to Regex("""\b(call|dial|ring)\b"""),
        Sensitive.LOGIN to Regex("""\b(log ?in|log ?on|sign ?in|password|passcode)\b"""),
    )
    private val SCHEME = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*):""")
    private val USSD = Regex("""^[*#][0-9*#]*#$""")

    /** Lowercases and turns ids like com.app:id/btn_sendMessage into words so \b matches. */
    internal fun words(label: String): String =
        (if (isId(label)) label.substringAfterLast('/') else label).replace(Regex("""([a-z])([A-Z])"""), "$1 $2").replace(Regex("""[_\-.:]"""), " ").lowercase()

    // A slash is only a resource-id separator in labels like pkg:id/name; "£4.99/month" and "Mum/Dad" are text.
    private fun isId(label: String) = ":id/" in label

    /** The label to show the owner: the one that matched, else visible text, else an id. */
    fun display(target: Target): String? =
        target.labels.firstOrNull { !isId(it) && classify(Target(target.pkg, listOf(it))) != null }
            ?: target.labels.firstOrNull { !isId(it) } ?: target.labels.firstOrNull()

    fun classify(target: Target?): Sensitive? {
        if (target == null) return null
        if (target.isPassword) return Sensitive.LOGIN
        val text = target.labels.joinToString(" | ") { words(it) }
        return SENSITIVE.firstOrNull { it.second.containsMatchIn(text) }?.first
    }

    fun decide(req: GateRequest, rules: Rules): Verdict {
        val tool = req.tool
        if (tool == REPLY) return reply(req, rules)
        if (tool == DELETE_EVENT) return Verdict.Ask("deleting a calendar event")
        if (tool in DONE_THEN_SHOWN) return if (req.guests) Verdict.Ask("an event with guests would tell them") else Verdict.Allow
        if (tool !in READ && tool !in INBOX && tool !in NAVIGATE && tool !in MIDDLE) return Verdict.Refuse("unknown tool")

        // type() appends to the field, so what must pass is the text the field would then hold.
        val urls = listOfNotNull(req.url, req.text?.let { (req.target?.current ?: "") + it }?.takeIf { looksLikeUrl(it) })
        for (u in urls) urlRefusal(u, rules)?.let { return Verdict.Refuse(it) }

        if (tool in READ || tool in INBOX || tool in NAVIGATE) return Verdict.Allow

        // Fail closed: a point with no window, or a window the service cannot read, is never "the foreground app".
        val pkg = req.target?.pkg ?: return Verdict.Refuse("no readable window at the target")
        if (pkg in PROTECTED_WINDOWS) return Verdict.Refuse("agents cannot act in $pkg")

        classify(req.target)?.let { kind ->
            standing(kind, req.screen, pkg, rules)?.let { return Verdict.Standing(it) }
            return Verdict.Ask("${kind.name.lowercase()} action in $pkg")
        }
        return if (pkg in rules.allowedApps) Verdict.Allow else Verdict.Ask("$pkg is not on your allowed list")
    }

    /**
     * A reply goes into a notification's own reply box, so it is always a send. The target is the notification's package
     * with the contact (if any) as its one label. A standing send rule applies only when that label,
     * the saved contact the notification is from (never its title, which a stranger can set), is exactly the rule's name
     * and the chat is not a group, never to words in the message or on screen.
     */
    private fun reply(req: GateRequest, rules: Rules): Verdict {
        val pkg = req.target?.pkg ?: return Verdict.Refuse("no notification to reply to")
        if (pkg in PROTECTED_WINDOWS) return Verdict.Refuse("agents cannot act in $pkg")
        val sender = req.target.labels.singleOrNull()?.trim().orEmpty()
        rules.standing.firstOrNull { !req.group && sender.isNotEmpty() && it.kind == Sensitive.SEND && it.who.equals(sender, ignoreCase = true) }
            ?.let { return Verdict.Standing("send ${it.who}") }
        return Verdict.Ask("send action in $pkg")
    }

    private val MARK = """(?:[£$€]|(?<![a-z])(?:gbp|usd|eur)(?![a-z]))"""
    private val BEFORE = Regex("""$MARK\s?([\d.,\u00a0 ]*\d)""")
    private val AFTER = Regex("""([\d][\d.,\u00a0 ]*)\s?$MARK""")
    private val CLEAN = Regex("""(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?""")
    private val FLAGS = Regex("""\[-?\d+,-?\d+,-?\d+,-?\d+\]((?: [a-z]+)*)$""")

    /** observe() prints labels raw, so a line break in one would forge a line; the dump runs every label through this. */
    fun oneLine(s: String): String = s.replace(Regex("""[\r\n\u0085\u2028\u2029]"""), " ")

    // The flags are the words after the line's last bounds: a label can say "] heading" but cannot come after the real bounds.
    private fun flags(line: String): List<String> = FLAGS.find(line)?.groupValues?.get(1)?.trim()?.split(' ').orEmpty()

    /** What observe() prints when it stopped at its node limit; a cut-short screen cannot vouch for a cap. */
    const val TRUNCATED = "[screen cut short]"

    /** The raw number text beside every currency mark, so an approval can bind to exactly what was shown. */
    internal fun marked(screen: String): List<String> {
        val text = screen.lowercase()
        return (BEFORE.findAll(text) + AFTER.findAll(text)).map { it.groupValues[1].trim() }.toList()
    }

    /** Every amount beside a currency mark, or null when any such number is not plainly readable. */
    internal fun amounts(screen: String): List<Double>? {
        val found = marked(screen)
        if (found.any { !CLEAN.matches(it) }) return null
        return found.map { it.replace(",", "").toDouble() }
    }

    // Only the target app's window names the recipient: the keyboard's suggestion strip would echo a name the agent typed.
    private fun windowText(screen: String, pkg: String): String =
        screen.split(Regex("""(?m)^(?=window )""")).filter { it.startsWith("window $pkg ") || it.startsWith("window $pkg\n") }.joinToString("\n")

    /**
     * The name of the owner's rule that covers this send or payment, or null. Only SEND and PAY can match.
     * A send needs the contact in the chat's heading: the window title or a heading element of the target app's window,
     * never an earlier message, a list or a field the agent typed into. A payee may appear anywhere in that window outside editable fields.
     * A payment needs at least one amount on screen, every amount (typed ones included) plainly readable and within the cap.
     */
    internal fun standing(kind: Sensitive, screen: String?, pkg: String, rules: Rules): String? {
        if (screen == null || TRUNCATED in screen || (kind != Sensitive.SEND && kind != Sensitive.PAY)) return null
        val lines = windowText(screen, pkg).lines().filterNot { "editable" in flags(it) }
        val shown = if (kind == Sensitive.SEND) lines.filter { it.startsWith("window ") || "heading" in flags(it) } else lines
        val text = shown.joinToString("\n") { if (it.startsWith("window ")) it.removePrefix("window $pkg") else it }
        val amounts = amounts(screen)
        return rules.standing.firstOrNull { r ->
            r.kind == kind && Regex("""\b${Regex.escape(r.who)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
                (kind == Sensitive.SEND || (!amounts.isNullOrEmpty() && amounts.all { it <= r.cap!! }))
        }?.let { "${kind.name.lowercase()} ${it.who}" }
    }

    private fun looksLikeUrl(s: String): Boolean = s.trim().let { SCHEME.containsMatchIn(it) && !it.contains(' ') || USSD.matches(it) }

    private fun urlRefusal(raw: String, rules: Rules): String? {
        val s = raw.trim()
        if (USSD.matches(s)) return "USSD code refused"
        val scheme = SCHEME.find(s)?.groupValues?.get(1)?.lowercase() ?: return "URL has no scheme"
        return if (scheme in rules.allowedUrlSchemes) null else "URL scheme $scheme: is not on your allowed list"
    }
}
