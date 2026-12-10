package dev.openuse.agent

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** One line the Mac relay streams back: a tool Claude is calling (step), its answer (done) or a failure (error). */
data class TaskEvent(val type: String, val text: String)

fun parseTaskEvent(line: String): TaskEvent? = try {
    JSONObject(line).let { TaskEvent(it.getString("type"), it.optString("text")) }
} catch (_: Exception) { null }

/** The relay answered with a status other than 200; nothing was accepted. */
class RelayStatus(val code: Int) : java.io.IOException("relay $code")
class NoRelayToken : IllegalStateException("no relay token")

/**
 * Sends the owner's task to the relay on the Mac (reached through `adb reverse`, see relay/AGENTS.md) and keeps
 * what came back for the panel and the standing notification. Claude drives the phone only through the MCP
 * server, so every action still passes the gate and the audit log; only the task itself is logged here, by length.
 */
object TaskRunner {
    private const val RELAY = "http://127.0.0.1:8766/task"

    private val busy = AtomicBoolean(false)
    @Volatile var lines: List<String> = emptyList()
    @Volatile var running = false
    @Volatile var onChange: (() -> Unit)? = null

    /**
     * A task is held on any failure before the relay accepted it, because the Mac being off shows up in several ways:
     * a refused or timed-out connection, or (adb reverse stays up after the relay stops) a connection closed at once.
     * 400 and 401 and a missing token are the owner's to fix, so retrying would never help.
     */
    internal fun holdable(e: Exception): Boolean = when (e) {
        is RelayStatus -> e.code != 400 && e.code != 401
        is NoRelayToken -> false
        else -> true
    }

    private const val RETRY_MS = 15_000L
    private val watching = AtomicBoolean(false)

    private fun held(app: Context) = HeldTask(File(app.filesDir, "held_task"))

    /** The task waiting for the Mac relay, if any. */
    fun heldText(ctx: Context): String? = held(ctx.applicationContext).text()

    /** Returns false when a task is already running or held. */
    fun start(ctx: Context, task: String): Boolean {
        val app = ctx.applicationContext
        val text = task.trim()
        if (text.isEmpty()) return false
        if (held(app).text() != null) { add(app, "A task is already held for the Mac. Cancel it first."); return false }
        if (!busy.compareAndSet(false, true)) { add(app, "Another task is still running."); return false }
        running = true
        lines = listOf("Task: $text")
        changed(app)
        Thread({ run(app, text, retry = false) }, "openuse-task").start()
        return true
    }

    /** Drops the held task; the watcher sees the file gone and stops. */
    fun cancelHeld(ctx: Context) {
        val app = ctx.applicationContext
        held(app).clear()
        lines = listOf("Held task cancelled.")
        changed(app)
    }

    /** Called when the app opens: a task held before the app was stopped keeps waiting. */
    fun resumeHeld(ctx: Context) {
        val app = ctx.applicationContext
        if (held(app).text() != null) watch(app)
    }

    // Runs on its own thread with [busy] held. A refused connection means the Mac relay is off: hold the task (once)
    // and wait; the task leaves the held file only once the relay has accepted it, so it can never run twice.
    private fun run(app: Context, text: String, retry: Boolean) {
        val log = FileAuditLog(File(app.filesDir, "audit.log"))
        val store = held(app)
        if (!retry) log.append(JSONObject().put("ts", System.currentTimeMillis()).put("tool", "task").put("decision", "start").put("text_len", text.length).toString())
        var accepted = false
        // A retry shows nothing until the relay takes the task, so the bar and notification do not claim work that is not running.
        val onAccepted = { accepted = true; store.clear(); if (retry) { running = true; lines = listOf("Task: $text"); changed(app) } }
        val outcome = try {
            if (send(File(app.filesDir, "relay_token"), text, onAccepted) { add(app, it) }) "ok" else "error"
        } catch (e: Exception) {
            if (!accepted && holdable(e)) {
                if (!retry) { store.hold(text); add(app, "The Mac relay is off. Your task is held and will be sent when it is back."); log.append(JSONObject().put("ts", System.currentTimeMillis()).put("tool", "task").put("outcome", "held").toString()) }
                "held"
            } else { add(app, "error: ${explain(e)}"); store.clear(); "error" }
        }
        if (outcome != "held") log.append(JSONObject().put("ts", System.currentTimeMillis()).put("tool", "task").put("outcome", outcome).toString())
        running = false
        busy.set(false)
        changed(app)
        if (outcome == "held") watch(app)
    }

    private fun watch(app: Context) {
        if (!watching.compareAndSet(false, true)) return
        Thread({
            try {
                while (held(app).text() != null) {
                    Thread.sleep(RETRY_MS)
                    val text = held(app).text() ?: break
                    if (!busy.compareAndSet(false, true)) continue
                    run(app, text, retry = true)
                }
            } finally { watching.set(false) }
        }, "openuse-held").start()
    }

    /** True when the relay ended with an answer, false when it ended with an error. */
    private fun send(tokenFile: File, task: String, onAccepted: () -> Unit, onLine: (String) -> Unit): Boolean {
        val token = tokenFile.takeIf { it.exists() }?.readText()?.trim().orEmpty()
        if (token.isEmpty()) throw NoRelayToken()
        val c = URL(RELAY).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 5_000
            c.readTimeout = 660_000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(JSONObject().put("task", task).toString().toByteArray()) }
            if (c.responseCode != 200) throw RelayStatus(c.responseCode)
            onAccepted()
            return c.inputStream.bufferedReader().use { r -> read(r, onLine) }
        } finally { c.disconnect() }
    }

    internal fun read(r: BufferedReader, onLine: (String) -> Unit): Boolean {
        var finished = false
        var answered = false
        for (line in r.lineSequence()) {
            val e = parseTaskEvent(line) ?: continue
            onLine(when (e.type) { "step" -> "· ${e.text}"; "done" -> e.text; else -> "error: ${e.text}" })
            finished = finished || e.type == "done" || e.type == "error"
            answered = answered || e.type == "done"
        }
        check(finished) { "the relay closed before an answer" }
        return answered
    }

    private fun explain(e: Exception) = when {
        e is NoRelayToken -> "This phone has no relay token yet. On the Mac, run ./setup.sh relay."
        e is RelayStatus && e.code == 401 -> "The relay refused this phone's token. Run ./setup.sh relay again."
        else -> e.message ?: "failed"
    }

    private fun add(ctx: Context, line: String) { lines = lines + line; changed(ctx) }

    private fun changed(ctx: Context) { Summon.notify(ctx); onChange?.invoke() }
}
