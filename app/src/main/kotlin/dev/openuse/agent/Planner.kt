package dev.openuse.agent

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A calendar event as the tools see it. [guests] are attendee addresses other than the calendar's own account. */
data class CalEvent(val id: Long, val title: String, val start: Long, val end: Long, val guests: List<String> = emptyList(), val recurring: Boolean = false, val allDay: Boolean = false)

/** The calendar and the clock app. Each method throws with a plain reason when it cannot do its job. */
interface Planner {
    /** Events overlapping [from, to) in epoch millis; throws when calendar access is not granted. */
    fun events(from: Long, to: Long): List<CalEvent>
    fun event(id: Long): CalEvent?
    fun insert(title: String, start: Long, end: Long, guests: List<String>): Long
    fun update(id: Long, start: Long, end: Long)
    fun delete(id: Long)
    fun setAlarm(hour: Int, minute: Int, label: String)
    /** Dismisses the alarms the clock app labels [label]. */
    fun dismissAlarmLabelled(label: String)
    fun dismissAlarmAt(hour: Int, minute: Int)
    fun setTimer(seconds: Int, label: String)
}

object NoPlanner : Planner {
    private fun no(): Nothing = throw IllegalStateException("the calendar and clock are not available here")
    override fun events(from: Long, to: Long) = no()
    override fun event(id: Long) = no()
    override fun insert(title: String, start: Long, end: Long, guests: List<String>) = no()
    override fun update(id: Long, start: Long, end: Long) = no()
    override fun delete(id: Long) = no()
    override fun setAlarm(hour: Int, minute: Int, label: String) = no()
    override fun dismissAlarmLabelled(label: String) = no()
    override fun dismissAlarmAt(hour: Int, minute: Int) = no()
    override fun setTimer(seconds: Int, label: String) = no()
}

/**
 * One thing the phone does to the calendar or clock itself: on the owner's Approve, or as the Undo of a change it already made.
 * For move and delete, [title], [expectStart] and [expectEnd] are the event as it was read; the action refuses if the event no longer matches,
 * so an approval or an Undo only ever touches the event the owner saw. [id] is the event; [start] and [end] are where it ends up.
 */
data class PlanAction(
    val op: String,
    val id: Long = 0,
    val title: String = "",
    val start: Long = 0,
    val end: Long = 0,
    val guests: List<String> = emptyList(),
    val expectStart: Long = 0,
    val expectEnd: Long = 0,
    val hour: Int = 0,
    val minute: Int = 0,
    val label: String = "",
    val seconds: Int = 0,
) {
    /** Exactly what the owner reads when this is parked, or (past) what the inbox says was done; built from the action so the words cannot differ from what runs. */
    fun describe(zone: ZoneId, past: Boolean = false): String {
        fun t(ms: Long) = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.UK).format(Instant.ofEpochMilli(ms).atZone(zone))
        fun span(s: Long, e: Long) = "${t(s)} to ${t(e).substringAfter(", ")}"
        fun v(now: String, then: String) = if (past) then else now
        val who = if (guests.isEmpty()) "" else " ${if (op == "add") "Invite" else "Guests"}: ${guests.joinToString(", ")}."
        return when (op) {
            "add" -> "${v("Add", "Added")} \"$title\", ${span(start, end)}.$who"
            "move" -> "${v("Move", "Moved")} \"$title\" from ${span(expectStart, expectEnd)} to ${span(start, end)}.$who"
            "delete" -> "${v("Delete", "Deleted")} \"$title\", ${span(expectStart, expectEnd)}.$who"
            "set_alarm" -> "${v("Set", "Set")} an alarm for %02d:%02d.".format(hour, minute)
            "dismiss_alarm" -> "${v("Cancel", "Cancelled")} the alarm${if (label.isEmpty()) " at %02d:%02d".format(hour, minute) else " set by OpenUse"}."
            "set_timer" -> "${v("Start", "Started")} a timer for ${seconds / 60} min ${seconds % 60} s."
            else -> op
        }
    }

    fun toJson(): JSONObject = JSONObject().put("op", op).put("id", id).put("title", title).put("start", start).put("end", end)
        .put("guests", JSONArray(guests)).put("expectStart", expectStart).put("expectEnd", expectEnd).put("hour", hour).put("minute", minute).put("label", label).put("seconds", seconds)

    companion object {
        fun fromJson(o: JSONObject) = PlanAction(o.getString("op"), o.getLong("id"), o.getString("title"), o.getLong("start"), o.getLong("end"),
            o.getJSONArray("guests").let { g -> (0 until g.length()).map(g::getString) }, o.getLong("expectStart"), o.getLong("expectEnd"), o.getInt("hour"), o.getInt("minute"), o.getString("label"), o.getInt("seconds"))
    }
}

/** One line, no tabs, trimmed and capped: how an event title is shown to agents and the owner, and so what a stored action holds. */
fun cleanText(s: String, max: Int = 100) = Gate.oneLine(s).replace('\t', ' ').trim().take(max)

object PlanRunner {
    /** Null when done, else why it could not be. */
    fun run(p: Planner, a: PlanAction): String? = try {
        when (a.op) {
            "add" -> { p.insert(a.title, a.start, a.end, a.guests); null }
            "move" -> changed(p, a) ?: run { p.update(a.id, a.start, a.end); null }
            "delete" -> changed(p, a) ?: run { p.delete(a.id); null }
            "set_alarm" -> { p.setAlarm(a.hour, a.minute, a.label); null }
            "set_timer" -> { p.setTimer(a.seconds, a.label); null }
            "dismiss_alarm" -> { if (a.label.isNotEmpty()) p.dismissAlarmLabelled(a.label) else p.dismissAlarmAt(a.hour, a.minute); null }
            else -> "unknown action ${a.op}"
        }
    } catch (e: Exception) { e.message ?: "it failed" }

    /** Why the event is no longer the one that was read, or null. Recurring and all-day events are never changed: the change would hit the whole series or the wrong day. */
    private fun changed(p: Planner, a: PlanAction): String? {
        val e = p.event(a.id) ?: return "that event is gone"
        if (e.recurring || e.allDay) return "repeating and all-day events are not changed by the agent"
        return if (cleanText(e.title) != a.title || e.start != a.expectStart || e.end != a.expectEnd) "the event changed since it was read" else null
    }
}
