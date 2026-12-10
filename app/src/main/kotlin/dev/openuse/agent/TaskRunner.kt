package dev.openuse.agent

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** One line the Mac relay streams back: a tool Claude is calling (step), its answer (done) or a failure (error). */
data class TaskEvent(val type: String, val text: String)

fun parseTaskEvent(line: String): TaskEvent? = try {
    JSONObject(line).let { TaskEvent(it.getString("type"), it.optString("text")) }
} catch (_: Exception) { null }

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

    /** Returns false when a task is already running. */
    fun start(ctx: Context, task: String): Boolean {
        val app = ctx.applicationContext
        val text = task.trim()
        if (text.isEmpty()) return false
        if (!busy.compareAndSet(false, true)) { add(app, "Another task is still running."); return false }
        running = true
        lines = listOf("Task: $text")
        changed(app)
        val log = FileAuditLog(File(app.filesDir, "audit.log"))
        log.append(JSONObject().put("ts", System.currentTimeMillis()).put("tool", "task").put("decision", "start").put("text_len", text.length).toString())
        Thread({
            val outcome = try { if (send(File(app.filesDir, "relay_token"), text) { add(app, it) }) "ok" else "error" } catch (e: Exception) { add(app, "error: ${explain(e)}"); "error" }
            log.append(JSONObject().put("ts", System.currentTimeMillis()).put("tool", "task").put("outcome", outcome).toString())
            running = false
            busy.set(false)
            changed(app)
        }, "openuse-task").start()
        return true
    }

    /** True when the relay ended with an answer, false when it ended with an error. */
    private fun send(tokenFile: File, task: String, onLine: (String) -> Unit): Boolean {
        val token = tokenFile.takeIf { it.exists() }?.readText()?.trim().orEmpty()
        check(token.isNotEmpty()) { "no relay token" }
        val c = URL(RELAY).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 5_000
            c.readTimeout = 660_000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(JSONObject().put("task", task).toString().toByteArray()) }
            check(c.responseCode == 200) { "relay ${c.responseCode}" }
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
        e is ConnectException -> "The Mac relay is not running. On the Mac, run ./setup.sh relay and leave it open."
        e.message == "no relay token" -> "This phone has no relay token yet. On the Mac, run ./setup.sh relay."
        e.message == "relay 401" -> "The relay refused this phone's token. Run ./setup.sh relay again."
        e.message == "relay 409" -> "The Mac is already running another task."
        else -> e.message ?: "failed"
    }

    private fun add(ctx: Context, line: String) { lines = lines + line; changed(ctx) }

    private fun changed(ctx: Context) { Summon.notify(ctx); onChange?.invoke() }
}
