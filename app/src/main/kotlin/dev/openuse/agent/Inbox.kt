package dev.openuse.agent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

enum class Status { PENDING, APPROVED, DENIED, EDITED, EXPIRED, CONSUMED, DONE, UNDO_REQUESTED, STANDING, RAN, FAILED, UNDONE }

/** What the phone itself does when the owner approves, with the agent session long gone: send [text] into the reply box of notification [key]. [sender], [pkg] and [shown] (the message being answered, as the owner saw it on the card) must still match it when it runs. */
data class StoredAction(val key: String, val pkg: String, val sender: String, val text: String, val shown: String)

/**
 * One thing an agent wants the owner to see. [key] fingerprints the action a parked item stands for,
 * so an approval can only release that same action. [preview] is what the owner reads before deciding.
 */
data class Item(
    val id: Int,
    val key: String,
    val kind: String,
    val app: String,
    val label: String,
    val preview: String,
    val createdAt: Long,
    val status: Status,
    val expiresAt: Long? = null,
    val edited: String? = null,
    val undoHint: String? = null,
    val resolvedAt: Long? = null,
    val action: StoredAction? = null,
    /** Why a stored action did not run. */
    val failure: String? = null,
    /** A calendar or clock change the phone makes on Approve; shown to the owner as [preview], never editable. */
    val plan: PlanAction? = null,
    /** How the phone reverses a DONE item when the owner taps Undo. */
    val undo: PlanAction? = null,
    /** A relay task started when the owner approves (a mail send the phone cannot repeat itself) or, on a done item, presses Undo. */
    val rerun: String? = null,
)

/**
 * The owner's inbox, kept in a file so parked items survive the app being stopped.
 * An approval of a plain item is a single-use ticket: the agent repeats the action and [consume] lets that one repeat through.
 * An item with a [StoredAction] is run by [runner] at the owner's decision instead, at most once; the phone does not need the agent.
 * Every decision is appended to the audit log; draft text never is.
 */
class Inbox(
    private val file: File,
    private val log: AuditLog,
    private val now: () -> Long = System::currentTimeMillis,
    private val onUrgent: (Item) -> Unit = {},
    /** Runs a stored action with the text to use; returns null when it ran, else why it could not. */
    private val runner: (StoredAction) -> String? = { "nothing can run this" },
    /** Runs a calendar or clock change; returns null when done, else why not. */
    private val planRunner: (PlanAction) -> String? = { "nothing can run this" },
    /** Starts a relay run for an item's [Item.rerun]; returns null when it started, else why not. */
    private val starter: (String) -> String? = { "nothing can run this" },
) {
    @Volatile var onChange: (() -> Unit)? = null
    private val items = load().toMutableList()

    @Synchronized fun all(): List<Item> = sweep().let { items.toList() }
    @Synchronized fun pending(): List<Item> = all().filter { it.status == Status.PENDING }

    /** Parks the action unless the same one is already waiting. Returns the item the agent should poll. */
    @Synchronized
    fun park(key: String, kind: String, app: String, label: String, preview: String, expiresInMinutes: Long?, action: StoredAction? = null, plan: PlanAction? = null, rerun: String? = null): Item {
        sweep()
        items.firstOrNull { it.status == Status.PENDING && it.key == key }?.let { return it }
        val t = now()
        val item = Item(nextId(), key, kind, app, label, preview.take(MAX_PREVIEW), t, Status.PENDING, expiresInMinutes?.takeIf { it > 0 }?.let { t + it * 60_000 }, action = action, plan = plan, rerun = rerun)
        add(item, "park")
        if (item.expiresAt != null) onUrgent(item)
        return item
    }

    /** A reversible thing already done (DONE, owner may Undo) or sent under a standing rule (STANDING). */
    @Synchronized
    fun record(status: Status, kind: String, app: String, label: String, summary: String, undoHint: String? = null, rule: String? = null, undo: PlanAction? = null, rerun: String? = null): Item {
        sweep()
        val item = Item(nextId(), "", kind, app, label, summary.take(MAX_PREVIEW), now(), status, undoHint = undoHint?.take(MAX_PREVIEW), undo = undo, rerun = rerun)
        add(item, if (status == Status.STANDING) "standing" else "done", rule)
        return item
    }

    /**
     * An item with a [Item.rerun] is approved first and then its run is started, because the run's repeat of the action needs the ticket.
     * If the run cannot start, the item goes back to waiting with the reason, so the approval releases nothing and the owner can try again.
     */
    @Synchronized fun approve(id: Int): Boolean {
        runStored(id, "approve", null)?.let { return it }
        if (!decide(id, Status.PENDING, Status.APPROVED, "approve") { it.copy(failure = null) }) return false
        val i = items.indexOfFirst { it.id == id }
        val why = items[i].rerun?.let(::start) ?: return true
        items[i] = items[i].copy(status = Status.PENDING, resolvedAt = null, failure = why.take(MAX_PREVIEW))
        logDecision("run_not_started", items[i]); save()
        return false
    }
    @Synchronized fun deny(id: Int) = decide(id, Status.PENDING, Status.DENIED, "deny")
    @Synchronized fun edit(id: Int, text: String) = runStored(id, "edit", text.take(MAX_PREVIEW)) ?: decide(id, Status.PENDING, Status.EDITED, "edit") { it.copy(edited = text.take(MAX_PREVIEW)) }

    /** A DONE item with a phone-run undo is reversed by the phone, at most once; any other asks the agent to reverse it. */
    @Synchronized
    fun undo(id: Int): Boolean {
        sweep()
        val i = items.indexOfFirst { it.id == id && it.status == Status.DONE }
        if (i < 0) return false
        val undo = items[i].undo ?: return undoByAgent(i)
        items[i] = items[i].copy(status = Status.UNDONE, resolvedAt = now())
        logDecision("undo", items[i]); save()
        finish(i, undo, "undo_failed", "undone")
        return true
    }

    /** A mail change is reversed by a relay run; a failure to start leaves the item done so the owner can try again. */
    private fun undoByAgent(i: Int): Boolean {
        val why = items[i].rerun?.let(::start)
        if (why != null) { items[i] = items[i].copy(failure = why.take(MAX_PREVIEW)); save(); return false }
        return decide(items[i].id, Status.DONE, Status.UNDO_REQUESTED, "undo")
    }

    private fun start(task: String): String? = try { starter(task) } catch (e: Exception) { e.message ?: "it failed" }

    /** True once per approval: the repeat of an approved action runs, a second repeat parks again. */
    @Synchronized
    fun consume(key: String): Boolean {
        sweep()
        val i = items.indexOfFirst { it.status == Status.APPROVED && it.key == key }
        if (i < 0) return false
        items[i] = items[i].copy(status = Status.CONSUMED, resolvedAt = now())
        save()
        return true
    }

    /**
     * Runs a waiting item's stored action, or returns null when the item has none (a plain item then takes the ticket path).
     * The item leaves PENDING and is saved before the action runs, so nothing can run it twice, even if the run crashes.
     * A blank edit runs nothing and leaves the item waiting.
     */
    private fun runStored(id: Int, word: String, edited: String?): Boolean? {
        sweep()
        val i = items.indexOfFirst { it.id == id && it.status == Status.PENDING }
        val item = items.getOrNull(i) ?: return null
        val action = item.action
        val plan = item.plan
        if (action == null && plan == null) return null
        if (edited != null && (plan != null || edited.isBlank())) return false
        items[i] = item.copy(status = Status.RAN, edited = edited, resolvedAt = now())
        logDecision(word, items[i]); save()
        finish(i, plan, "run_failed", "ran") { runner(action!!.copy(text = edited ?: action.text)) }
        return true
    }

    // The item has already left its waiting state and been saved, so a crash or a second tap cannot run it twice.
    private fun finish(i: Int, plan: PlanAction?, failWord: String, okWord: String, send: () -> String? = { null }) {
        val why = try { if (plan != null) planRunner(plan) else send() } catch (e: Exception) { e.message ?: "it failed" }
        if (why != null) {
            items[i] = items[i].copy(status = Status.FAILED, failure = why.take(MAX_PREVIEW), resolvedAt = now())
            logDecision(failWord, items[i]); save()
        } else logDecision(okWord, items[i])
    }

    @Synchronized
    fun describe(id: Int): String {
        val it = all().firstOrNull { it.id == id } ?: return "no item $id"
        return when (it.status) {
            Status.EDITED -> "edited: the owner changed it to: ${it.edited}. Nothing was sent; redo it with this text and park it again."
            Status.UNDO_REQUESTED -> "undo_requested: the owner wants this reversed${it.undoHint?.let { h -> " ($h)" } ?: ""}.${if (it.rerun != null) " A run on the Mac is undoing it; do not repeat it." else ""}"
            Status.RAN -> if (it.plan != null) "ran: the owner approved and the phone did it. Nothing more to do; do not repeat it." else "ran: the owner approved and the phone sent it${it.edited?.let { " with the owner's own text" } ?: ""}. Nothing more to do; do not repeat it."
            Status.UNDONE -> "undone: the owner reversed this and the phone did it. Do not redo it."
            Status.FAILED -> if (it.undo != null) "failed: the owner tapped Undo but the phone could not reverse it (${it.failure}). It is still done." else "failed: the owner approved but the phone could not do it (${it.failure}). Nothing was sent."
            Status.APPROVED -> if (it.rerun != null) "approved: a run on the Mac is repeating the action with this approval. Do not repeat it." else "approved: repeat the exact same action once, now."
            else -> it.status.name.lowercase()
        }
    }

    private fun decide(id: Int, from: Status, to: Status, word: String, change: (Item) -> Item = { it }): Boolean {
        sweep()
        val i = items.indexOfFirst { it.id == id && it.status == from }
        if (i < 0) return false
        items[i] = change(items[i]).copy(status = to, resolvedAt = now())
        logDecision(word, items[i])
        save()
        return true
    }

    // Unanswered urgent items and unused approvals lapse; a lapsed approval must never release an action later.
    private fun sweep() {
        val t = now()
        var changed = false
        for (i in items.indices) {
            val it = items[i]
            val lapsed = (it.status == Status.PENDING && it.expiresAt != null && it.expiresAt <= t) ||
                (it.status == Status.APPROVED && (it.resolvedAt ?: 0) + APPROVAL_TTL_MS <= t)
            if (lapsed) { items[i] = it.copy(status = Status.EXPIRED, resolvedAt = t); logDecision("expire", items[i]); changed = true }
        }
        if (changed) save()
    }

    private fun add(item: Item, word: String, rule: String? = null) {
        items += item
        if (items.size > MAX_ITEMS) items.indexOfFirst { it.status != Status.PENDING && it.status != Status.APPROVED }.takeIf { it >= 0 }?.let(items::removeAt)
        logDecision(word, item, rule)
        save()
    }

    private fun logDecision(word: String, it: Item, rule: String? = null) {
        log.append(JSONObject().put("ts", now()).put("event", "decision").put("decision", word).put("item", it.id)
            .put("kind", it.kind).put("app", it.app).also { e -> rule?.let { r -> e.put("rule", r) } }.toString())
    }

    private fun nextId() = (items.maxOfOrNull { it.id } ?: 0) + 1

    private fun save() {
        val a = JSONArray()
        for (i in items) a.put(JSONObject().put("id", i.id).put("key", i.key).put("kind", i.kind).put("app", i.app).put("label", i.label)
            .put("preview", i.preview).put("createdAt", i.createdAt).put("status", i.status.name).put("expiresAt", i.expiresAt)
            .put("edited", i.edited).put("undoHint", i.undoHint).put("resolvedAt", i.resolvedAt)
            .put("failure", i.failure).put("plan", i.plan?.toJson()).put("undo", i.undo?.toJson()).put("rerun", i.rerun).put("action", i.action?.let { a -> JSONObject().put("key", a.key).put("pkg", a.pkg).put("sender", a.sender).put("text", a.text).put("shown", a.shown) }))
        val tmp = File(file.path + ".tmp").also { it.writeText(a.toString()) }
        check(tmp.renameTo(file)) { "could not save the inbox" }
        onChange?.invoke()
    }

    // An unreadable file starts empty: a pending item lost is safe, because nothing runs without a fresh park and approval.
    private fun load(): List<Item> = try {
        val a = JSONArray(file.takeIf { it.exists() }?.readText() ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it).let { o ->
            Item(o.getInt("id"), o.getString("key"), o.getString("kind"), o.getString("app"), o.getString("label"), o.getString("preview"),
                o.getLong("createdAt"), Status.valueOf(o.getString("status")), o.optLong("expiresAt").takeIf { o.has("expiresAt") && !o.isNull("expiresAt") },
                o.optString("edited").takeIf { !o.isNull("edited") && o.has("edited") }, o.optString("undoHint").takeIf { !o.isNull("undoHint") && o.has("undoHint") },
                o.optLong("resolvedAt").takeIf { o.has("resolvedAt") && !o.isNull("resolvedAt") },
                o.optJSONObject("action")?.let { a -> StoredAction(a.getString("key"), a.getString("pkg"), a.getString("sender"), a.getString("text"), a.getString("shown")) },
                o.optString("failure").takeIf { !o.isNull("failure") && o.has("failure") },
                o.optJSONObject("plan")?.let(PlanAction::fromJson), o.optJSONObject("undo")?.let(PlanAction::fromJson),
                o.optString("rerun").takeIf { !o.isNull("rerun") && o.has("rerun") })
        } }
    } catch (_: Exception) { emptyList() }

    companion object {
        const val APPROVAL_TTL_MS = 10 * 60_000L
        const val MAX_PREVIEW = 1000
        private const val MAX_ITEMS = 200

        /** Identifies an action by what it would do and where, plus [context] (the draft and amounts the owner read); coordinates are left out because the screen may move. */
        fun key(tool: String, target: Target?, foreground: String?, text: String?, url: String?, context: String = ""): String {
            val raw = listOf(tool, target?.pkg ?: foreground.orEmpty(), target?.labels?.sorted()?.joinToString("|").orEmpty(), text.orEmpty(), url.orEmpty(), context).joinToString("\u0000")
            return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
        }

        /** Epoch millis of the first batch time strictly after [after]; null when no times are set. */
        fun nextBatch(after: Long, times: List<String>, zone: ZoneId): Long? {
            val day = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
            return (0..1).flatMap { d -> times.map { day.plusDays(d.toLong()).atTime(LocalTime.parse(it)).atZone(zone).toInstant().toEpochMilli() } }
                .filter { it > after }.minOrNull()
        }
    }
}
