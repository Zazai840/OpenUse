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
    fun dismissShade()
    fun back(): Boolean
    fun home(): Boolean
    fun openApp(pkg: String, url: String?): Boolean
    fun listApps(): List<Pair<String, String>>
    fun notifications(): List<String>
}

class Screenshot(val jpeg: ByteArray, val width: Int, val height: Int)

fun interface Approver { fun ask(summary: String, timeoutSeconds: Long): Boolean }

fun interface AuditLog { fun append(line: String) }

/** A tool result: text lines plus an optional image. */
class ToolResult(val text: String, val isError: Boolean = false, val image: Screenshot? = null)

class Tools(
    private val phone: Phone,
    private val rules: () -> Rules,
    private val approver: Approver,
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
        tool("tap", "Tap a point in screen pixels. Asks the owner first for pay, send, delete, call or log-in buttons.", "x" to "integer", "y" to "integer")
        tool("type", "Type text into the focused field (tap the field first).", "text" to "string")
        tool("swipe", "Swipe between two points in screen pixels.", "x1" to "integer", "y1" to "integer", "x2" to "integer", "y2" to "integer", "durationMs?" to "integer")
        tool("back", "Press Back.")
        tool("home", "Press Home.")
        tool("open_app", "Launch an app by package name, optionally opening a URL in it (only schemes on the owner's allow list).", "package" to "string", "url?" to "string")
        tool("list_apps", "List launchable apps as package and label.")
        tool("read_notifications", "Read the active notifications.")
    }

    // One call at a time: an approval waits on the owner and the screen must not change under it.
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

    private fun run(name: String, a: JSONObject, entry: JSONObject): ToolResult {
        val req = when (name) {
            "tap" -> GateRequest(name, phone.targetAt(a.getInt("x"), a.getInt("y")), phone.foreground())
            "swipe" -> GateRequest(name, phone.targetAt(a.getInt("x1"), a.getInt("y1")), phone.foreground())
            "type" -> GateRequest(name, phone.focusedField(), phone.foreground(), text = a.getString("text"))
            "open_app" -> GateRequest(name, url = a.optString("url").ifEmpty { null })
            else -> GateRequest(name, foreground = phone.foreground())
        }
        entry.put("app", req.target?.pkg ?: req.foreground ?: "")
        req.target?.let(Gate::display)?.let { entry.put("label", it.take(80)) }
        // Typed text is never logged: it may be a password or a private message.
        req.text?.let { entry.put("text_len", it.length) }
        req.url?.let { entry.put("url", it.take(200)) }

        val rules = rules()
        when (val v = Gate.decide(req, rules)) {
            Verdict.Allow -> entry.put("decision", "allow")
            is Verdict.Refuse -> {
                entry.put("decision", "refuse").put("detail", v.reason)
                return ToolResult("refused: ${v.reason}", isError = true)
            }
            is Verdict.Ask -> {
                val what = "$name ${entry.optString("label").let { if (it.isEmpty()) "" else "\"$it\" " }}(${v.reason})"
                entry.put("decision", "ask")
                if (!approver.ask(what, rules.askTimeoutSeconds)) {
                    entry.put("approval", "denied")
                    return ToolResult("denied: the owner did not approve; nothing was done", isError = true)
                }
                entry.put("approval", "approved")
                // The owner may have answered from the pulled-down shade, which would take the tap and hide the target.
                phone.dismissShade()
                // The screen may have changed while the owner decided; approval covers only what was asked.
                if (name == "tap" || name == "swipe") {
                    val x = if (name == "tap") a.getInt("x") else a.getInt("x1")
                    val y = if (name == "tap") a.getInt("y") else a.getInt("y1")
                    if (!settles { phone.targetAt(x, y) == req.target }) return ToolResult("refused: the screen changed while waiting; nothing was done", isError = true)
                } else if (name == "type" && !settles { phone.focusedField() == req.target }) {
                    return ToolResult("refused: the focused field changed while waiting; nothing was done", isError = true)
                }
            }
        }
        return execute(name, a, req.target?.current.orEmpty())
    }

    // The shade animates away asynchronously, so the first re-read can still see the system UI; only a persistent mismatch means the screen changed.
    private fun settles(same: () -> Boolean): Boolean {
        repeat(6) { if (same()) return true; Thread.sleep(300) }
        return same()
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
        "list_apps" -> ToolResult(phone.listApps().joinToString("\n") { "${it.first}  ${it.second}" })
        else -> ToolResult(phone.notifications().joinToString("\n").ifEmpty { "no notifications" })
    }

    private fun done(ok: Boolean, word: String) = if (ok) ToolResult(word) else ToolResult("$word failed", true)
}
