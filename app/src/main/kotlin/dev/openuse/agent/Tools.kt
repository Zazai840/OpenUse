package dev.openuse.agent

import org.json.JSONArray
import org.json.JSONObject

/** The phone as the tools see it; AndroidPhone implements it, tests fake it. */
interface Phone {
    fun foreground(): String?
    fun observe(): String
    fun screenshot(): Screenshot?
    fun targetAt(x: Int, y: Int): Target?
    fun focusedField(): Target?
    fun tap(x: Int, y: Int): Boolean
    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean
    // expectedCurrent is the field text the gate judged; the write must refuse if the field no longer holds it.
    fun type(text: String, expectedCurrent: String): Boolean
    fun back(): Boolean
    fun home(): Boolean
    fun openApp(pkg: String, url: String?): Boolean
    fun listApps(): List<Pair<String, String>>
    fun notifications(): List<Note>
    /** Sends [text] into the reply box of the notification [key]; null when sent, else why not. */
    fun reply(key: String, pkg: String, sender: String, shown: String, text: String): String?
    /** Display names of contacts containing [name]; null when contacts access is not granted. */
    fun findContacts(name: String): List<String>?
}

/** One active notification as an agent sees it. [key] is Android's own id for it; [canReply] says it has a free-text reply box. [contact] is the saved contact the app says it is from, never the title, which a stranger can set. */
data class Note(val key: String, val pkg: String, val title: String, val text: String, val canReply: Boolean, val group: Boolean, val contact: String? = null)

class Screenshot(val jpeg: ByteArray, val width: Int, val height: Int)

fun interface AuditLog { fun append(line: String) }

/** A tool result: text lines plus an optional image. */
class ToolResult(val text: String, val isError: Boolean = false, val image: Screenshot? = null)

class Tools(
    private val phone: Phone,
    private val rules: () -> Rules,
    private val inbox: Inbox,
    private val log: AuditLog,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val definitions: JSONArray = JSONArray().apply {
        fun tool(name: String, desc: String, vararg props: Pair<String, String>) = put(JSONObject().apply {
            put("name", name); put("description", desc)
            put("inputSchema", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply { props.forEach { (k, t) -> put(k.removeSuffix("?"), JSONObject().put("type", t)) } })
                put("required", JSONArray(props.filter { !it.first.endsWith("?") }.map { it.first }))
            })
        })
        tool("observe_screen", "Describe the visible screen as text: every element with its label and bounds [left,top,right,bottom] in pixels.")
        tool("screenshot", "Take a screenshot (JPEG, full resolution; tap coordinates match its pixels).")
        tool("tap", "Tap a point in screen pixels. Parks pay, send, delete, call and log-in buttons in the owner's inbox instead of pressing them; add preview (the draft or summary the owner should read) and expires_minutes (urgent: notifies at once, lapses after that long).", "x" to "integer", "y" to "integer", "preview?" to "string", "expires_minutes?" to "integer")
        tool("type", "Type text into the focused field (tap the field first).", "text" to "string")
        tool("swipe", "Swipe between two points in screen pixels.", "x1" to "integer", "y1" to "integer", "x2" to "integer", "y2" to "integer", "durationMs?" to "integer")
        tool("back", "Press Back.")
        tool("home", "Press Home.")
        tool("open_app", "Launch an app by package name, optionally opening a URL in it (only schemes on the owner's allow list).", "package" to "string", "url?" to "string")
        tool("list_apps", "List launchable apps as package and label.")
        tool("read_notifications", "Read the active notifications, one per line: key, package, title (the sender), text, and reply (a reply box exists) or no-reply, separated by tabs.")
        tool("reply_notification", "Reply to a notification through its own reply box (key from read_notifications). A send: it parks the draft in the owner's inbox and the phone sends it when they approve, even after you have finished, so do not wait or repeat it. A standing rule for that sender sends it at once.", "key" to "string", "text" to "string")
        tool("find_contact", "Find contacts by name (display names only, up to 10). Read-only; needs contacts access.", "name" to "string")
        tool("record_done", "Tell the owner about a reversible thing you already did (e.g. moved an appointment). It appears in their inbox with an Undo button.", "summary" to "string", "undo_hint?" to "string")
        tool("check_approval", "Ask what the owner decided about a parked item: pending, approved, denied, edited (with their text), expired, undo_requested, ran (the phone did it for the owner) or failed (the phone could not).", "id" to "integer")
    }

    // One call at a time: the gate's read of the screen and the action it judged must not interleave with another call.
    @Synchronized
    fun call(name: String, args: JSONObject): ToolResult {
        val entry = JSONObject().put("ts", now()).put("tool", name)
        val result = try {
            run(name, args, entry)
        } catch (e: Exception) {
            entry.put("decision", entry.optString("decision", "error"))
            ToolResult("error: ${e.message}", isError = true)
        }
        entry.put("outcome", if (result.isError) "error" else "ok")
        if (result.isError) entry.put("detail", result.text.take(200))
        log.append(entry.toString())
        return result
    }

    private fun reply(a: JSONObject, entry: JSONObject, rules: Rules): ToolResult {
        val text = a.getString("text")
        if (text.isBlank() || text.length > Inbox.MAX_PREVIEW) return ToolResult("a reply must be 1 to ${Inbox.MAX_PREVIEW} characters", true)
        val note = phone.notifications().firstOrNull { it.key == a.getString("key") } ?: return ToolResult("no such notification; read_notifications again", true)
        if (!note.canReply) return ToolResult("that notification has no reply box", true)
        entry.put("app", note.pkg).put("text_len", text.length)
        val v = Gate.decide(GateRequest("reply_notification", Target(note.pkg, listOfNotNull(note.contact)), text = text, group = note.group), rules)
        val label = "Reply to ${note.title.take(60)}"
        val action = StoredAction(note.key, note.pkg, note.title, text, note.text.take(Replies.SHOWN_MAX))
        return when (v) {
            is Verdict.Refuse -> { entry.put("decision", "refuse").put("detail", v.reason); ToolResult("refused: ${v.reason}", true) }
            is Verdict.Standing -> {
                entry.put("decision", "standing").put("rule", v.rule)
                val why = phone.reply(note.key, note.pkg, note.title, action.shown, text)
                if (why != null) return ToolResult("not sent: $why", true)
                inbox.record(Status.STANDING, "send", note.pkg, label, text, rule = v.rule)
                ToolResult("sent under the owner's standing rule")
            }
            else -> {
                entry.put("decision", "ask")
                val item = inbox.park(Inbox.key("reply_notification", null, note.pkg, text, note.key), "send", note.pkg, label, text, null, action)
                entry.put("approval", "parked").put("item", item.id)
                ToolResult("parked: item ${item.id} waits in the owner's inbox; nothing was sent. When they approve, the phone sends this itself: do not repeat it and do not wait. check_approval ${item.id} shows what happened.")
            }
        }
    }

    private fun run(name: String, a: JSONObject, entry: JSONObject): ToolResult {
        val rules = rules()
        if (name == "reply_notification") return reply(a, entry, rules)
        val base = when (name) {
            "tap" -> GateRequest(name, phone.targetAt(a.getInt("x"), a.getInt("y")), phone.foreground())
            "swipe" -> GateRequest(name, phone.targetAt(a.getInt("x1"), a.getInt("y1")), phone.foreground())
            "type" -> GateRequest(name, phone.focusedField(), phone.foreground(), text = a.getString("text"))
            "open_app" -> GateRequest(name, url = a.optString("url").ifEmpty { null })
            else -> GateRequest(name, foreground = phone.foreground())
        }
        val kind = Gate.classify(base.target)
        // A payment is read for its amounts even without a rule: they are part of what an approval covers.
        val needsScreen = (kind == Sensitive.SEND && rules.standing.isNotEmpty()) || kind == Sensitive.PAY
        val req = if (needsScreen) base.copy(screen = phone.observe()) else base
        entry.put("app", req.target?.pkg ?: req.foreground ?: "")
        req.target?.let(Gate::display)?.let { entry.put("label", it.take(80)) }
        // Typed text is never logged: it may be a password or a private message.
        req.text?.let { entry.put("text_len", it.length) }
        req.url?.let { entry.put("url", it.take(200)) }

        var standingRule: String? = null
        when (val v = Gate.decide(req, rules)) {
            Verdict.Allow -> entry.put("decision", "allow")
            is Verdict.Refuse -> {
                entry.put("decision", "refuse").put("detail", v.reason)
                return ToolResult("refused: ${v.reason}", isError = true)
            }
            is Verdict.Standing -> { entry.put("decision", "standing").put("rule", v.rule); standingRule = v.rule }
            is Verdict.Ask -> {
                entry.put("decision", "ask")
                val key = Inbox.key(name, req.target, req.foreground, req.text, req.url, approvalContext(req))
                // An approval releases one repeat of exactly this action; the live gate decision above still stands behind it.
                if (inbox.consume(key)) {
                    entry.put("approval", "approved")
                } else {
                    val item = inbox.park(key, kind?.name?.lowercase() ?: "app", entry.optString("app"), entry.optString("label", name), preview(name, req, a), a.optLong("expires_minutes").takeIf { it > 0 })
                    entry.put("approval", "parked").put("item", item.id)
                    return ToolResult("parked: item ${item.id} waits in the owner's inbox (${v.reason}); nothing was done. Poll check_approval with id ${item.id}; when it says approved, repeat this exact action once.")
                }
            }
        }
        val result = execute(name, a, req.target?.current.orEmpty())
        if (standingRule != null && !result.isError) inbox.record(Status.STANDING, kind!!.name.lowercase(), entry.optString("app"), entry.optString("label", name), preview(name, req, a), rule = standingRule)
        return result
    }

    // An approval must cover what the owner read: the draft in the field and the amounts on screen, not only the button.
    private fun approvalContext(req: GateRequest): String {
        val draft = phone.focusedField()?.takeIf { !it.isPassword }?.current.orEmpty()
        val amounts = req.screen?.let { Gate.marked(it).sorted().joinToString("|") }.orEmpty()
        return "$draft\u0000$amounts"
    }

    // What the screen holds is trusted over what the agent says it holds; the agent's words are labelled as such.
    private fun preview(name: String, req: GateRequest, a: JSONObject): String {
        if (name == "type") return if (req.target?.isPassword == true) "(password field)" else req.text.orEmpty()
        val field = phone.focusedField()?.takeIf { !it.isPassword && it.current.isNotBlank() }?.current
        val shown = field ?: a.optString("preview").takeIf { it.isNotEmpty() }?.let { "Agent says: $it" }.orEmpty()
        val amounts = req.screen?.let { Gate.amounts(it) }?.takeIf { it.isNotEmpty() }?.joinToString(", ") { "%.2f".format(it) }
        return if (amounts == null) shown else "$shown\nAmounts on screen: $amounts".trim()
    }

    private fun execute(name: String, a: JSONObject, expectedCurrent: String): ToolResult = when (name) {
        "observe_screen" -> ToolResult(phone.observe())
        "screenshot" -> phone.screenshot()?.let { ToolResult("screenshot ${it.width}x${it.height}", image = it) } ?: ToolResult("screenshot failed", true)
        "tap" -> done(phone.tap(a.getInt("x"), a.getInt("y")), "tapped")
        "swipe" -> done(phone.swipe(a.getInt("x1"), a.getInt("y1"), a.getInt("x2"), a.getInt("y2"), a.optLong("durationMs", 300)), "swiped")
        "type" -> done(phone.type(a.getString("text"), expectedCurrent), "typed")
        "back" -> done(phone.back(), "back")
        "home" -> done(phone.home(), "home")
        "open_app" -> done(phone.openApp(a.getString("package"), a.optString("url").ifEmpty { null }), "opened")
        "record_done" -> inbox.record(Status.DONE, "done", "", "", a.getString("summary"), a.optString("undo_hint").ifEmpty { null }).let { ToolResult("recorded as item ${it.id}") }
        "check_approval" -> ToolResult(inbox.describe(a.getInt("id")))
        "list_apps" -> ToolResult(phone.listApps().joinToString("\n") { "${it.first}  ${it.second}" })
        "find_contact" -> phone.findContacts(a.getString("name"))?.let { ToolResult(it.take(10).joinToString("\n").ifEmpty { "no contact matches" }) } ?: ToolResult("contacts access is not granted", true)
        else -> ToolResult(phone.notifications().joinToString("\n") { n ->
            listOf(n.key, n.pkg, n.title, n.text, if (n.canReply) "reply" else "no-reply").joinToString("\t") { Gate.oneLine(it).replace('\t', ' ') }
        }.ifEmpty { "no notifications" })
    }

    private fun done(ok: Boolean, word: String) = if (ok) ToolResult(word) else ToolResult("$word failed", true)
}
