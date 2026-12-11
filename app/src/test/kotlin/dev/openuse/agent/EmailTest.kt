package dev.openuse.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Source: part 4 (email-screen) of the pack 1 plan. Questions 3 and 4: Gmail; archive and label run unasked and are shown with Undo.
// A send parks with its draft and Approve starts a relay run that repeats it; sends and deletes always ask.
class EmailTest {
    private val gm = Email.PKG
    private val draft = "Thanks Priya, Thursday at 3 works for me."

    private class FakePhone : Phone {
        val done = mutableListOf<String>()
        override fun foreground() = "com.google.android.gm"
        override fun observe() = "window"
        override fun screenshot() = null
        override fun targetAt(x: Int, y: Int) = Target("com.google.android.gm", listOf("Send"))
        override fun focusedField() = Target("com.google.android.gm", listOf("Compose email"), current = "Thanks Priya, Thursday at 3 works for me.")
        override fun tap(x: Int, y: Int) = true.also { done += "tap" }
        override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) = true
        override fun type(text: String, expectedCurrent: String) = true
        override fun back() = true
        override fun home() = true
        override fun openApp(pkg: String, url: String?) = true
        override fun listApps() = emptyList<Pair<String, String>>()
        override fun notifications() = emptyList<Note>()
        override fun reply(key: String, pkg: String, sender: String, shown: String, text: String): String? = null
        override fun findContacts(name: String): List<String>? = emptyList()
    }

    private val started = mutableListOf<String>()
    private var startSays: String? = null
    private val file = java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }
    private val inbox = Inbox(file, {}, starter = { started += it; startSays })
    private val phone = FakePhone()
    private val tools = Tools(phone, { Rules(allowedApps = setOf(gm)) }, inbox, {})
    private fun tapSend() = tools.call("tap", JSONObject().put("x", 900).put("y", 2200))

    @Test fun aSendParksWithItsDraftAndNothingIsTapped() {
        assertTrue(tapSend().text.startsWith("parked: item 1"))
        assertEquals(emptyList<String>(), phone.done); assertEquals(emptyList<String>(), started)
        assertEquals(draft, inbox.pending().single().preview)
    }

    @Test fun approveStartsOneRunWithTheDraftAndItsRepeatedSendGoesThroughOnce() {
        tapSend()
        assertTrue(inbox.approve(1))
        assertEquals(Email.sendTask(draft), started.single())
        assertTrue(started.single().contains(draft))
        assertFalse(tapSend().isError); assertEquals(listOf("tap"), phone.done)
        assertTrue(tapSend().text.startsWith("parked: item 2"))
        assertEquals(listOf("tap"), phone.done); assertEquals(1, started.size)
    }

    @Test fun denyStartsNoRun() {
        tapSend(); assertTrue(inbox.deny(1))
        assertEquals(emptyList<String>(), started)
        assertTrue(tapSend().text.startsWith("parked: item 2"))
    }

    @Test fun aRunThatCannotStartLeavesTheItemWaitingAndReleasesNothing() {
        tapSend(); startSays = "another task is running"
        assertFalse(inbox.approve(1))
        assertEquals(Status.PENDING, inbox.all().single().status)
        assertEquals("another task is running", inbox.all().single().failure)
        assertTrue(tapSend().text.startsWith("parked: item 1")); assertEquals(emptyList<String>(), phone.done)
        startSays = null
        assertTrue(inbox.approve(1)); assertNull(inbox.all().single().failure)
    }

    @Test fun aSendInAnotherAppKeepsTheTicketPathAndStartsNoRun() {
        inbox.park("k", "send", "com.example.chat", "Send", "hi", null)
        assertTrue(inbox.approve(1)); assertTrue(inbox.consume("k"))
        assertEquals(emptyList<String>(), started); assertEquals(Status.CONSUMED, inbox.all().single().status)
    }

    @Test fun archivingIsShownWithUndoAndUndoStartsARunWithTheHintOnce() {
        val r = tools.call("record_done", JSONObject().put("summary", "Archived 3 receipts").put("undo_hint", "move the 3 Receipts emails back to Inbox").put("package", gm))
        assertFalse(r.isError)
        assertTrue(inbox.undo(1)); assertFalse(inbox.undo(1))
        assertEquals(Email.undoTask("move the 3 Receipts emails back to Inbox"), started.single())
    }

    @Test fun anUndoThatCannotStartKeepsTheItemDoneForAnotherTry() {
        tools.call("record_done", JSONObject().put("summary", "Labelled Travel").put("undo_hint", "remove label Travel").put("package", gm))
        startSays = "another task is running"
        assertFalse(inbox.undo(1)); assertEquals(Status.DONE, inbox.all().single().status)
        startSays = null
        assertTrue(inbox.undo(1)); assertEquals(Status.UNDO_REQUESTED, inbox.all().single().status)
    }

    @Test fun aDoneItemOutsideTheMailAppStartsNoRunOnUndo() {
        tools.call("record_done", JSONObject().put("summary", "Moved dentist").put("undo_hint", "move it back"))
        assertTrue(inbox.undo(1)); assertEquals(emptyList<String>(), started)
    }

    @Test fun theRunSurvivesTheAppBeingStopped() {
        tapSend()
        val again = Inbox(file, {}, starter = { started += it; null })
        assertTrue(again.approve(1)); assertEquals(Email.sendTask(draft), started.single())
    }

    @Test fun theSweepCoversEmailAndNeverDeletes() {
        assertTrue(Sweeps.PROMPT.contains(Email.ROUTINE))
        assertTrue(Email.ROUTINE.contains("Never delete"))
        assertEquals("2 new email", Sweeps.digest(0, 0, 2, null))
    }
}
