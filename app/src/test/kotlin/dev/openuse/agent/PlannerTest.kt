package dev.openuse.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

// Source: part 2 (calendar-alarms) of the pack 1 plan: calendar read, add and move are done then shown with an Undo the phone runs;
// delete and any event with guests park and the phone does them on Approve; alarms and timers go through the clock app.
class PlannerTest {
    private val zone = ZoneId.of("Europe/London")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    private class FakePlanner : Planner {
        val events = mutableMapOf<Long, CalEvent>()
        val clock = mutableListOf<String>()
        var nextId = 100L
        override fun events(from: Long, to: Long) = events.values.filter { it.end > from && it.start < to }.sortedBy { it.start }
        override fun event(id: Long) = events[id]
        override fun insert(title: String, start: Long, end: Long, guests: List<String>) = nextId++.also { events[it] = CalEvent(it, title, start, end, guests) }
        override fun update(id: Long, start: Long, end: Long) { events[id] = events.getValue(id).copy(start = start, end = end) }
        override fun delete(id: Long) { events.remove(id) }
        override fun setAlarm(hour: Int, minute: Int, label: String) { clock += "set %02d:%02d $label".format(hour, minute) }
        override fun dismissAlarmLabelled(label: String) { clock += "dismiss label $label" }
        override fun dismissAlarmAt(hour: Int, minute: Int) { clock += "dismiss %02d:%02d".format(hour, minute) }
        override fun setTimer(seconds: Int, label: String) { clock += "timer $seconds $label" }
    }

    // The calendar and clock tools never touch the phone's screen.
    private val noPhone: Phone = java.lang.reflect.Proxy.newProxyInstance(Phone::class.java.classLoader, arrayOf(Phone::class.java)) { _, m, _ -> error("phone must not be used: ${m.name}") } as Phone

    private val planner = FakePlanner().apply { events[7] = CalEvent(7, "Lunch with Sam", at("2026-12-11T12:00"), at("2026-12-11T13:00")) }
    private val file = java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }
    private val inbox = Inbox(file, { }, planRunner = { PlanRunner.run(planner, it) })
    private val tools = Tools(noPhone, { Rules() }, inbox, { }, now = { 1_700_000_000_000L }, planner = planner, zone = zone)
    private fun call(name: String, json: String) = tools.call(name, JSONObject(json))
    private val lunch get() = planner.events.getValue(7)

    @Test fun readingEventsListsIdTitleTimesAndGuests() {
        planner.events[8] = CalEvent(8, "Dentist\tTue", at("2026-12-11T15:00"), at("2026-12-11T16:00"), listOf("d@x.org"))
        val r = call("calendar_events", """{"from":"2026-12-11T00:00","to":"2026-12-12T00:00"}""")
        assertEquals("7\tLunch with Sam\t2026-12-11T12:00\t2026-12-11T13:00\t\n8\tDentist Tue\t2026-12-11T15:00\t2026-12-11T16:00\td@x.org", r.text)
        assertTrue(call("calendar_events", """{"from":"2026-12-11T00:00","to":"2027-02-01T00:00"}""").isError)
    }

    @Test fun movingAMeetingIsDoneAtOnceShownWithUndoAndUndoRestoresIt() {
        val r = call("calendar_move", """{"id":7,"start":"2026-12-11T14:00","end":"2026-12-11T15:00"}""")
        assertTrue(r.text, r.text.startsWith("done and shown"))
        assertEquals(at("2026-12-11T14:00") to at("2026-12-11T15:00"), lunch.start to lunch.end)
        val item = inbox.all().single()
        assertEquals(Status.DONE, item.status)
        assertEquals("Moved \"Lunch with Sam\" from Fri 11 Dec, 12:00 to 13:00 to Fri 11 Dec, 14:00 to 15:00.", item.preview)
        assertTrue(inbox.undo(item.id))
        assertEquals(at("2026-12-11T12:00") to at("2026-12-11T13:00"), lunch.start to lunch.end)
        assertEquals(Status.UNDONE, inbox.all().single().status)
        assertFalse(inbox.undo(item.id))
    }

    @Test fun undoDoesNothingWhenTheOwnerChangedTheEventAfterTheMove() {
        call("calendar_move", """{"id":7,"start":"2026-12-11T14:00","end":"2026-12-11T15:00"}""")
        planner.events[7] = lunch.copy(start = at("2026-12-11T16:00"), end = at("2026-12-11T17:00"))
        assertTrue(inbox.undo(1))
        assertEquals(at("2026-12-11T16:00"), lunch.start)
        assertEquals("failed: the owner tapped Undo but the phone could not reverse it (the event changed since it was read). It is still done.", inbox.describe(1))
    }

    @Test fun addingAnEventIsDoneAndUndoDeletesOnlyThatEvent() {
        assertTrue(call("calendar_add", """{"title":"Gym","start":"2026-12-12T07:00","end":"2026-12-12T08:00"}""").text.startsWith("done and shown"))
        assertEquals(2, planner.events.size)
        assertTrue(inbox.undo(1))
        assertEquals(setOf(7L), planner.events.keys)
    }

    @Test fun anInviteParksChangesNothingAndApproveAddsItOnceWithItsGuests() {
        val r = call("calendar_add", """{"title":"Team lunch","start":"2026-12-12T12:00","end":"2026-12-12T13:00","guests":"a@x.org, b@x.org"}""")
        assertTrue(r.text, r.text.startsWith("parked: item 1"))
        assertEquals(setOf(7L), planner.events.keys)
        assertEquals("Add \"Team lunch\", Sat 12 Dec, 12:00 to 13:00. Invite: a@x.org, b@x.org.", inbox.pending().single().preview)
        assertTrue(inbox.approve(1)); assertFalse(inbox.approve(1))
        assertEquals(listOf("a@x.org", "b@x.org"), planner.events.getValue(100).guests)
        assertEquals(2, planner.events.size)
    }

    @Test fun denyingAnInviteOrADeleteChangesNothing() {
        call("calendar_add", """{"title":"Team lunch","start":"2026-12-12T12:00","end":"2026-12-12T13:00","guests":"a@x.org"}""")
        call("calendar_delete", """{"id":7}""")
        assertTrue(inbox.deny(1)); assertTrue(inbox.deny(2))
        assertEquals(setOf(7L), planner.events.keys)
    }

    @Test fun deleteAlwaysParksAndApproveDeletesTheEventTheOwnerRead() {
        assertTrue(call("calendar_delete", """{"id":7}""").text.startsWith("parked: item 1"))
        assertEquals("Delete \"Lunch with Sam\", Fri 11 Dec, 12:00 to 13:00.", inbox.pending().single().preview)
        assertTrue(planner.events.containsKey(7))
        assertTrue(inbox.approve(1))
        assertFalse(planner.events.containsKey(7))
        assertEquals(Status.RAN, inbox.all().single().status)
    }

    @Test fun anApprovedDeleteRefusesWhenTheEventChangedAfterTheOwnerReadIt() {
        call("calendar_delete", """{"id":7}""")
        planner.events[7] = lunch.copy(title = "Board meeting")
        assertTrue(inbox.approve(1))
        assertTrue(planner.events.containsKey(7))
        assertEquals(Status.FAILED, inbox.all().single().status)
    }

    @Test fun movingAnEventWithGuestsParksAndAPlanItemCannotBeEdited() {
        planner.events[7] = lunch.copy(guests = listOf("sam@x.org"))
        assertTrue(call("calendar_move", """{"id":7,"start":"2026-12-11T14:00","end":"2026-12-11T15:00"}""").text.startsWith("parked"))
        assertEquals(at("2026-12-11T12:00"), lunch.start)
        assertFalse(inbox.edit(1, "Delete everything"))
        assertEquals(1, inbox.pending().size)
        assertTrue(inbox.approve(1))
        assertEquals(at("2026-12-11T14:00"), lunch.start)
    }

    @Test fun repeatingEventsAreRefusedAndBadArgumentsReachNothing() {
        planner.events[9] = CalEvent(9, "Standup", at("2026-12-11T09:00"), at("2026-12-11T09:15"), recurring = true)
        assertTrue(call("calendar_delete", """{"id":9}""").isError)
        assertTrue(call("calendar_move", """{"id":9,"start":"2026-12-11T10:00","end":"2026-12-11T10:15"}""").isError)
        assertTrue(call("calendar_move", """{"id":404,"start":"2026-12-11T10:00","end":"2026-12-11T10:15"}""").isError)
        assertTrue(call("calendar_move", """{"id":7,"start":"2026-12-11T15:00","end":"2026-12-11T14:00"}""").isError)
        assertTrue(call("calendar_add", """{"title":"x","start":"2026-12-11T10:00","end":"2026-12-11T11:00","guests":"not an address"}""").isError)
        assertEquals(emptyList<Item>(), inbox.all())
    }

    @Test fun alarmsAndTimersGoThroughTheClockAndUndoUsesTheLabelOnlyOpenUseSet() {
        assertTrue(call("set_alarm", """{"time":"07:30","label":"Gym"}""").text.startsWith("done and shown"))
        val gym = Regex("""set 07:30 (OpenUse Gym [0-9a-z]{1,6})""").matchEntire(planner.clock.single())!!.groupValues[1]
        assertEquals("Set an alarm for 07:30.", inbox.all().single().preview)
        assertTrue(inbox.undo(1))
        assertEquals("dismiss label $gym", planner.clock.last())
        call("set_timer", """{"seconds":300}""")
        assertTrue(planner.clock.last(), Regex("""timer 300 OpenUse [0-9a-z]{1,6}""").matches(planner.clock.last()))
        assertEquals("Started a timer for 5 min 0 s.", inbox.all().last().preview)
        call("cancel_alarm", """{"time":"06:00"}""")
        assertEquals("dismiss 06:00", planner.clock.last())
        assertTrue(inbox.undo(3))
        assertTrue(planner.clock.last(), Regex("""set 06:00 OpenUse [0-9a-z]{1,6}""").matches(planner.clock.last()))
        call("set_alarm", """{"time":"07:30","label":"Gym"}""")
        val labels = planner.clock.filter { it.startsWith("set ") }.map { it.substringAfter(" ").substringAfter(" ") }
        assertEquals("two alarms must never share a label", labels.size, labels.toSet().size)
        assertTrue(call("set_alarm", """{"time":"25:00"}""").isError)
        assertTrue(call("set_timer", """{"seconds":0}""").isError)
    }

    // Source: review finding: the stored title is cleaned (one line, trimmed, 100 characters), so the re-read check must clean the provider's title the same way.
    @Test fun anEventWithALongOrMultiLineTitleCanStillBeMovedAndUndone() {
        val title = " Planning\nsession " + "x".repeat(120)
        planner.events[7] = lunch.copy(title = title)
        assertTrue(call("calendar_move", """{"id":7,"start":"2026-12-11T14:00","end":"2026-12-11T15:00"}""").text.startsWith("done and shown"))
        assertEquals(at("2026-12-11T14:00"), lunch.start)
        assertTrue(inbox.undo(1))
        assertEquals(at("2026-12-11T12:00"), lunch.start)
        assertEquals(Status.UNDONE, inbox.all().single().status)
    }

    // Source: review finding: an item with no phone-run undo (a timer) must not offer an Undo the agent never reads.
    @Test fun aTimerRecordsNoPhoneRunUndoSoTheInboxCanHideTheButton() {
        call("set_timer", """{"seconds":60}""")
        assertEquals(null, inbox.all().single().undo)
    }

    @Test fun aClockWithNoAppIsReportedAndRecordsNothing() {
        val broken = object : Planner by planner { override fun setAlarm(hour: Int, minute: Int, label: String) = error("no clock app on this phone") }
        val r = Tools(noPhone, { Rules() }, inbox, { }, planner = broken, zone = zone).call("set_alarm", JSONObject("""{"time":"07:30"}"""))
        assertEquals("not done: no clock app on this phone", r.text)
        assertEquals(emptyList<Item>(), inbox.all())
    }

    @Test fun planActionsAndUndosSurviveARestart() {
        call("calendar_move", """{"id":7,"start":"2026-12-11T14:00","end":"2026-12-11T15:00"}""")
        call("calendar_delete", """{"id":7}""")
        val again = Inbox(file, { }, planRunner = { PlanRunner.run(planner, it) })
        assertTrue(again.undo(1)); assertEquals(at("2026-12-11T12:00"), lunch.start)
        // The Undo moved the event back, so the delete the owner read (at the moved time) no longer matches and must not run.
        assertTrue(again.approve(2)); assertTrue(planner.events.containsKey(7))
        assertEquals(Status.FAILED, again.all().last().status)
    }

    // Source: the plan's note for part 1 extended to part 2: an approval or an Undo runs at most once, and only on the event the owner saw.
    // Random owner decisions, with the event moved by someone else in between, are generated with a fixed seed; the expected end state follows from the order.
    @Test fun anApprovalOrUndoRunsAtMostOnceAndNeverOnAnEventThatChanged() {
        val rnd = Random(2026)
        repeat(2000) {
            val p = FakePlanner().apply { events[7] = CalEvent(7, "Lunch", at("2026-12-11T12:00"), at("2026-12-11T13:00")) }
            var runs = 0
            val ib = Inbox(java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }, { }, planRunner = { a -> runs++; PlanRunner.run(p, a) })
            val t = Tools(noPhone, { Rules() }, ib, { }, planner = p, zone = zone)
            val name = listOf("calendar_move", "calendar_delete").random(rnd)
            t.call(name, JSONObject(if (name == "calendar_move") """{"id":7,"start":"2026-12-11T14:00","end":"2026-12-11T15:00"}""" else """{"id":7}"""))
            val moved = ib.all().single().status == Status.DONE
            val elsewhere = rnd.nextBoolean()
            if (elsewhere) p.events[7] = p.events.getValue(7).copy(start = at("2026-12-11T18:00"), end = at("2026-12-11T19:00"))
            val changed = p.events[7]
            repeat(rnd.nextInt(1, 5)) { if (moved) ib.undo(1) else if (rnd.nextBoolean()) ib.approve(1) else ib.deny(1) }
            assertTrue("ran $runs times", runs <= 1)
            if (elsewhere) assertEquals("an event changed by someone else must be left alone", changed, p.events[7])
        }
    }
}
