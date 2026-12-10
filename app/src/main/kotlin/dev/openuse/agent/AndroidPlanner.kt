package dev.openuse.agent

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import java.time.ZoneId

/** Android's calendar provider and the clock app's alarm intents; no screen is driven. */
class AndroidPlanner(private val ctx: Context) : Planner {
    private val resolver get() = ctx.contentResolver

    private fun need() {
        val p = android.content.pm.PackageManager.PERMISSION_GRANTED
        check(ctx.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == p && ctx.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR) == p) { "calendar access is not granted" }
    }

    // Attendees other than the calendar's own account: the people an edit would tell.
    private fun guests(eventId: Long, owner: String?): List<String> =
        resolver.query(CalendarContract.Attendees.CONTENT_URI, arrayOf(CalendarContract.Attendees.ATTENDEE_EMAIL), "${CalendarContract.Attendees.EVENT_ID}=?", arrayOf("$eventId"), null)
            ?.use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }.orEmpty()
            .filter { !it.isNullOrBlank() && !it.equals(owner, ignoreCase = true) }

    override fun events(from: Long, to: Long): List<CalEvent> {
        need()
        val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END)
        // Instances carries each occurrence's own times; the Events row of a repeating event only has the series' first start.
        val rows = CalendarContract.Instances.query(resolver, cols, from, to)?.use { c ->
            generateSequence { if (c.moveToNext()) Triple(c.getLong(0), c.getLong(1), c.getLong(2)) else null }.take(100).toList()
        }.orEmpty()
        return rows.mapNotNull { (id, begin, end) -> event(id)?.copy(start = begin, end = end) }.sortedBy { it.start }
    }

    override fun event(id: Long): CalEvent? {
        need()
        val cols = arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND, CalendarContract.Events.RRULE, CalendarContract.Events.ALL_DAY, CalendarContract.Events.OWNER_ACCOUNT, CalendarContract.Events.DELETED)
        return resolver.query(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), cols, null, null, null)?.use { c ->
            if (!c.moveToFirst() || c.getInt(6) != 0) return null
            val start = c.getLong(1)
            CalEvent(id, c.getString(0).orEmpty(), start, if (c.isNull(2)) start else c.getLong(2), guests(id, c.getString(5)), recurring = !c.getString(3).isNullOrEmpty(), allDay = c.getInt(4) != 0)
        }
    }

    override fun insert(title: String, start: Long, end: Long, guests: List<String>): Long {
        need()
        val calendar = resolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.VISIBLE}=1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL}>=${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}", null, "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID}")
            ?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: error("no calendar on this phone can be written to")
        val id = resolver.insert(CalendarContract.Events.CONTENT_URI, ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendar); put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, start); put(CalendarContract.Events.DTEND, end)
            put(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            if (guests.isNotEmpty()) put(CalendarContract.Events.HAS_ATTENDEE_DATA, 1)
        })?.lastPathSegment?.toLong() ?: error("the calendar refused the event")
        for (g in guests) resolver.insert(CalendarContract.Attendees.CONTENT_URI, ContentValues().apply {
            put(CalendarContract.Attendees.EVENT_ID, id); put(CalendarContract.Attendees.ATTENDEE_EMAIL, g)
            put(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE)
            put(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_REQUIRED)
            put(CalendarContract.Attendees.ATTENDEE_STATUS, CalendarContract.Attendees.ATTENDEE_STATUS_INVITED)
        })
        return id
    }

    override fun update(id: Long, start: Long, end: Long) {
        need()
        val n = resolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), ContentValues().apply {
            put(CalendarContract.Events.DTSTART, start); put(CalendarContract.Events.DTEND, end)
        }, null, null)
        check(n == 1) { "the calendar did not change the event" }
    }

    override fun delete(id: Long) {
        need()
        check(resolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null) == 1) { "the calendar did not delete the event" }
    }

    private fun clock(intent: Intent) {
        try { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { error("no clock app on this phone") }
    }

    override fun setAlarm(hour: Int, minute: Int, label: String) = clock(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute)
        .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true))

    override fun dismissAlarmLabelled(label: String) = clock(Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL).putExtra(AlarmClock.EXTRA_MESSAGE, label))

    override fun dismissAlarmAt(hour: Int, minute: Int) = clock(Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
        .putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute))

    override fun setTimer(seconds: Int, label: String) = clock(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
}
