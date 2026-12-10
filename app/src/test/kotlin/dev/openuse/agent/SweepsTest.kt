package dev.openuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Intent: task pack 1 part 3 (message-sweeps), answers to question 1 (sweeps run 30 minutes before each batch) and the plan's
 * digest line (done, waiting, what the sweep skipped). One sweep is held while the Mac is off: TaskRunner already holds one task and refuses a second (HomeTest).
 */
class SweepsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val zone = ZoneId.of("Europe/London")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private val times = listOf("08:00", "18:00")

    @Test fun sweepsRunThirtyMinutesBeforeEachBatch() {
        assertEquals(at("2026-12-10T17:30:00"), Sweeps.next(at("2026-12-10T09:30:00"), times, zone))
        assertEquals(at("2026-12-11T07:30:00"), Sweeps.next(at("2026-12-10T17:30:00"), times, zone))
        assertEquals(at("2026-12-11T07:30:00"), Sweeps.next(at("2026-12-10T17:45:00"), times, zone))
        assertNull(Sweeps.next(at("2026-12-10T09:30:00"), emptyList(), zone))
    }

    @Test fun aNotificationIsCountedOnceAndSurvivesARestart() {
        val f = tmp.newFile("notes").also { it.delete() }
        val n = SweepNotes(f)
        assertTrue(n.note("sms@100", Kind.MESSAGE))
        assertFalse(n.note("sms@100", Kind.MESSAGE))
        assertTrue(n.note("sms@200", Kind.MESSAGE))
        assertTrue(n.note("gmail@300", Kind.EMAIL))
        val again = SweepNotes(f)
        assertEquals(2, again.messages)
        assertEquals(1, again.email)
        assertFalse(again.note("gmail@300", Kind.EMAIL))
    }

    @Test fun aBatchStartsTheNextRoundEmpty() {
        var t = 1_000L
        val n = SweepNotes(tmp.newFile("notes").also { it.delete() }) { t }
        n.note("a@1", Kind.MESSAGE); n.skip("sweep skipped: another task was running")
        t = 5_000L
        n.reset()
        assertEquals(0, n.messages); assertNull(n.skipped); assertEquals(5_000L, n.since)
        assertTrue(n.note("b@2", Kind.EMAIL))
        assertFalse(n.note("a@1", Kind.MESSAGE))
    }

    @Test fun digestNamesWaitingDoneAndWhatWasSkipped() {
        assertEquals("3 waiting · 1 done · 2 email for you · sweep held, Mac off", Sweeps.digest(3, 1, 2, "sweep held, Mac off"))
        assertEquals("1 waiting", Sweeps.digest(1, 0, 0, null))
        assertNull(Sweeps.digest(0, 0, 0, null))
    }

    @Test fun doneCountsOnlyReversibleOrStandingWorkAfterTheLastBatch() {
        fun item(id: Int, s: Status, created: Long, resolved: Long? = null) = Item(id, "k$id", "send", "app", "l", "p", created, s, resolvedAt = resolved)
        val items = listOf(
            item(1, Status.DONE, 50), item(2, Status.DONE, 150), item(3, Status.STANDING, 160),
            item(4, Status.RAN, 10, resolved = 170), item(5, Status.PENDING, 180), item(6, Status.DENIED, 190, resolved = 191), item(7, Status.FAILED, 10, resolved = 200),
        )
        assertEquals(3, Sweeps.doneSince(items, 100))
    }
}
