package dev.openuse.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// Source: part 1 (approve-runs) of the pack 1 plan: a parked reply carries a stored action the phone runs on Approve
// (Edit runs it with the owner's text) with no agent running; a standing send rule matches the notification's sender.
class ApproveRunsTest {
    private val sms = "com.google.android.apps.messaging"
    private val sam = Note("0|$sms|7|sam", sms, "Sam", "7 tonight?", canReply = true, group = false, contact = "Sam")

    private class Phone2(var notes: List<Note>) : Phone {
        override fun foreground() = null
        override fun observe() = ""
        override fun screenshot() = null
        override fun targetAt(x: Int, y: Int) = null
        override fun focusedField() = null
        override fun tap(x: Int, y: Int) = false
        override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) = false
        override fun type(text: String, expectedCurrent: String) = false
        override fun back() = false
        override fun home() = false
        override fun openApp(pkg: String, url: String?) = false
        override fun listApps() = emptyList<Pair<String, String>>()
        val sent = mutableListOf<String>()
        override fun notifications() = notes
        override fun reply(key: String, pkg: String, sender: String, shown: String, text: String): String? = null.also { sent += "$sender: $text" }
        var contacts: List<String>? = listOf("Samantha Lee", "Sam Okafor")
        override fun findContacts(name: String) = contacts?.filter { it.contains(name, ignoreCase = true) }
    }

    private val log = mutableListOf<String>()
    private val ran = mutableListOf<StoredAction>()
    private var runnerSays: String? = null
    private val file = java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }
    private val inbox = Inbox(file, { log += it }, runner = { a -> ran += a; runnerSays })
    private val phone = Phone2(listOf(sam))
    private fun tools(rules: Rules = Rules()) = Tools(phone, { rules }, inbox, { log += it })
    private fun reply(text: String, key: String = sam.key) = tools().call("reply_notification", JSONObject().put("key", key).put("text", text))

    @Test fun aReplyParksWithItsDraftAndSendsNothing() {
        val r = reply("Yes, 7 works")
        assertTrue(r.text, r.text.startsWith("parked: item 1"))
        assertEquals(emptyList<String>(), phone.sent); assertEquals(emptyList<StoredAction>(), ran)
        val item = inbox.pending().single()
        assertEquals("Reply to Sam", item.label); assertEquals("Yes, 7 works", item.preview)
        assertEquals(StoredAction(sam.key, sms, "Sam", "Yes, 7 works", "7 tonight?"), item.action)
    }

    @Test fun approveRunsTheStoredActionOnceWithNoAgentCalling() {
        reply("Yes, 7 works")
        assertTrue(inbox.approve(1))
        assertEquals(listOf(StoredAction(sam.key, sms, "Sam", "Yes, 7 works", "7 tonight?")), ran)
        assertFalse(inbox.approve(1)); assertFalse(inbox.edit(1, "x")); assertFalse(inbox.deny(1))
        assertEquals(1, ran.size)
        assertTrue(inbox.describe(1).startsWith("ran:"))
        assertEquals(emptyList<Item>(), inbox.pending())
    }

    @Test fun editRunsTheOwnersTextNotTheDraft() {
        reply("Yes, 7 works")
        assertTrue(inbox.edit(1, "Make it 8"))
        assertEquals("Make it 8", ran.single().text)
        assertTrue(inbox.describe(1).contains("owner's own text"))
    }

    @Test fun aBlankEditRunsNothingAndKeepsTheItemWaiting() {
        reply("Yes, 7 works")
        assertFalse(inbox.edit(1, "  "))
        assertEquals(emptyList<StoredAction>(), ran); assertEquals(1, inbox.pending().size)
    }

    @Test fun denyRunsNothingAndARepeatedReplyParksAgain() {
        reply("Yes, 7 works")
        assertTrue(inbox.deny(1))
        assertTrue(reply("Yes, 7 works").text.startsWith("parked: item 2"))
        assertEquals(emptyList<StoredAction>(), ran)
    }

    @Test fun aRunThatCannotSendReportsFailedAndIsNeverRetried() {
        runnerSays = "that notification is gone"
        reply("Yes, 7 works")
        assertTrue(inbox.approve(1))
        assertEquals("failed: the owner approved but the phone could not do it (that notification is gone). Nothing was sent.", inbox.describe(1))
        assertFalse(inbox.approve(1)); assertEquals(1, ran.size)
    }

    @Test fun anApprovedItemSurvivesTheAppBeingRestartedWithItsAction() {
        reply("Yes, 7 works")
        val again = Inbox(file, { }, runner = { a -> ran += a; null })
        assertTrue(again.approve(1))
        assertEquals("Yes, 7 works", ran.single().text)
    }

    @Test fun aStandingRuleForTheSenderSendsAtOnceAndOthersPark() {
        val rules = Rules(standing = listOf(StandingRule(Sensitive.SEND, "Sam")))
        val r = tools(rules).call("reply_notification", JSONObject().put("key", sam.key).put("text", "On my way"))
        assertEquals("sent under the owner's standing rule", r.text)
        assertEquals(listOf("Sam: On my way"), phone.sent)
        assertEquals(Status.STANDING, inbox.all().single().status)
        val mum = sam.copy(key = "0|$sms|8|mum", title = "Mum", contact = "Mum")
        phone.notes = listOf(sam, mum)
        assertTrue(tools(rules).call("reply_notification", JSONObject().put("key", mum.key).put("text", "Hi Sam, call me")).text.startsWith("parked"))
        assertEquals(1, phone.sent.size)
    }

    @Test fun aStandingRuleNeedsASavedContactNotJustATitle() {
        val rules = Rules(standing = listOf(StandingRule(Sensitive.SEND, "Sam")))
        phone.notes = listOf(sam.copy(contact = null), sam.copy(key = "k2", title = "S.", contact = "Samuel"))
        for (k in listOf(sam.key, "k2")) assertTrue(tools(rules).call("reply_notification", JSONObject().put("key", k).put("text", "ok")).text.startsWith("parked"))
        phone.notes = listOf(sam.copy(key = "k3", title = "Sammy", contact = "Sam"))
        assertEquals("sent under the owner's standing rule", tools(rules).call("reply_notification", JSONObject().put("key", "k3").put("text", "ok")).text)
        assertEquals(listOf("Sammy: ok"), phone.sent)
    }

    @Test fun aStandingRuleNeverCoversAGroupChatOrAnotherNameOnTheSameTitle() {
        val rules = Rules(standing = listOf(StandingRule(Sensitive.SEND, "Sam")))
        phone.notes = listOf(sam.copy(group = true), sam.copy(key = "k2", title = "Sam's Pizza", contact = "Sam's Pizza"))
        for (k in listOf(sam.key, "k2")) assertTrue(tools(rules).call("reply_notification", JSONObject().put("key", k).put("text", "ok")).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.sent)
    }

    @Test fun readNotificationsGivesKeyAndReplyBoxPresenceOnTabSeparatedLines() {
        phone.notes = listOf(sam, sam.copy(key = "k2", title = "Bank\nalert", canReply = false))
        val lines = tools().call("read_notifications", JSONObject()).text.lines()
        assertEquals("0|$sms|7|sam\t$sms\tSam\t7 tonight?\treply", lines[0])
        assertEquals("k2\t$sms\tBank alert\t7 tonight?\tno-reply", lines[1])
    }

    @Test fun aReplyToAGoneOrBoxlessNotificationIsRefusedBeforeParking() {
        assertTrue(reply("hi", key = "missing").isError)
        phone.notes = listOf(sam.copy(canReply = false))
        assertTrue(reply("hi").isError)
        assertTrue(reply(" ").isError)
        assertTrue(reply("x".repeat(Inbox.MAX_PREVIEW + 1)).isError)
        assertEquals(emptyList<Item>(), inbox.all())
    }

    @Test fun anAgentCannotReplyToOpenUsesOwnNotifications() {
        phone.notes = listOf(sam.copy(pkg = "dev.openuse.agent"))
        assertTrue(reply("approve").text.startsWith("refused"))
    }

    @Test fun findContactGivesNamesOnlyAndRefusesWithoutPermission() {
        assertEquals("Samantha Lee\nSam Okafor", tools().call("find_contact", JSONObject().put("name", "sam")).text)
        phone.contacts = null
        assertTrue(tools().call("find_contact", JSONObject().put("name", "sam")).isError)
    }

    // Source: the plan's note for part 1: an approved stored action runs at most once, and only the action the owner read.
    // Sequences of owner decisions are generated with a fixed seed; the expected text follows from which decision came first.
    @Test fun anApprovedStoredActionRunsAtMostOnceAndOnlyWhatTheOwnerRead() {
        val rnd = Random(417)
        repeat(3000) {
            val runs = mutableListOf<StoredAction>()
            val inbox = Inbox(java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }, { }, runner = { a -> runs += a; if (rnd.nextInt(4) == 0) "gone" else null })
            val ids = List(rnd.nextInt(1, 4)) { n -> inbox.park("k$n", "send", "p", "Reply", "draft $n", null, StoredAction("n$n", "p", "S", "draft $n", "m")).id }
            val first = mutableMapOf<Int, String?>()
            repeat(rnd.nextInt(1, 12)) {
                val id = ids.random(rnd)
                val owner = "own ${rnd.nextInt(100)}"
                when (rnd.nextInt(3)) {
                    0 -> inbox.approve(id).also { if (it) first.putIfAbsent(id, null) }
                    1 -> inbox.edit(id, owner).also { if (it) first.putIfAbsent(id, owner) }
                    else -> inbox.deny(id).also { if (it) first.putIfAbsent(id, "denied") }
                }
            }
            for (id in ids) {
                val ranFor = runs.filter { it.key == "n${ids.indexOf(id)}" }
                val decided = first[id]
                assertTrue("item $id ran ${ranFor.size} times", ranFor.size <= 1)
                if (decided == "denied" || id !in first) assertTrue(ranFor.isEmpty())
                else assertEquals(decided ?: "draft ${ids.indexOf(id)}", ranFor.single().text)
            }
        }
    }
}
