package dev.openuse.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

// Source: the agents-drive goal: every call passes the gate and is logged; a send stops for approval
// and does nothing on Deny; refused URLs never reach the phone.
class ToolsTest {
    private val messages = "com.google.android.apps.messaging"

    private class FakePhone : Phone {
        val done = mutableListOf<String>()
        val typedOver = mutableListOf<String>()
        var field = Target("com.google.android.apps.messaging", listOf("Text message"))
        var sendButton = Target("com.google.android.apps.messaging", listOf("Send"))
        var onTargetCall: (() -> Unit)? = null
        override fun foreground() = "com.google.android.apps.messaging"
        var screen = "window"
        override fun observe() = screen
        override fun screenshot() = Screenshot(byteArrayOf(1, 2, 3), 10, 20)
        override fun targetAt(x: Int, y: Int): Target { onTargetCall?.invoke(); return sendButton }
        override fun focusedField() = field
        override fun tap(x: Int, y: Int) = true.also { done += "tap $x,$y" }
        override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) = true.also { done += "swipe" }
        override fun type(text: String, expectedCurrent: String) = true.also { done += "type"; typedOver += expectedCurrent }
        override fun back() = true.also { done += "back" }
        override fun home() = true.also { done += "home" }
        override fun openApp(pkg: String, url: String?) = true.also { done += "open $pkg $url" }
        override fun listApps() = listOf("com.android.settings" to "Settings")
        override fun notifications() = listOf(Note("0|com.x|1", "com.x", "Title", "Body", false, false))
        override fun reply(key: String, pkg: String, sender: String, shown: String, text: String): String? = null
        override fun findContacts(name: String): List<String>? = emptyList()
    }

    private val log = mutableListOf<String>()
    private val phone = FakePhone()
    private var clock = 1_700_000_000_000
    private val inbox = Inbox(java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }, { log += it }, now = { clock })
    private fun tools(rules: Rules = Rules(allowedApps = setOf(messages))) = Tools(
        phone, { rules }, inbox, { log += it }, now = { clock },
    )
    private val tapSend = """{"x":900,"y":2200}"""

    private fun args(json: String) = JSONObject(json)

    // Source: approve-only plan part 2: ask-first actions park instead of blocking, and Deny does nothing.
    @Test fun anAskFirstTapParksAndDoesNothing() {
        phone.field = Target(messages, listOf("Text message"), current = "Yes, 7 works")
        val r = tools().call("tap", args(tapSend))
        assertFalse(r.isError)
        assertTrue(r.text.startsWith("parked: item 1"))
        assertEquals(emptyList<String>(), phone.done)
        val item = inbox.pending().single()
        assertEquals("Send", item.label); assertEquals("send", item.kind); assertEquals("Yes, 7 works", item.preview)
        val e = JSONObject(log.first { it.contains("\"tool\"") })
        assertEquals("ask", e.getString("decision")); assertEquals("parked", e.getString("approval"))
    }

    @Test fun denyDoesNothingEvenIfTheAgentRepeatsTheTap() {
        tools().call("tap", args(tapSend))
        assertTrue(inbox.deny(1))
        val again = tools().call("tap", args(tapSend))
        assertTrue(again.text.startsWith("parked: item 2"))
        assertEquals(emptyList<String>(), phone.done)
        assertEquals("denied", inbox.describe(1))
    }

    @Test fun repeatingAWaitingTapDoesNotPileUpItems() {
        repeat(3) { tools().call("tap", args(tapSend)) }
        assertEquals(1, inbox.pending().size)
    }

    @Test fun anApprovalReleasesExactlyOneRepeat() {
        tools().call("tap", args(tapSend))
        assertTrue(inbox.approve(1))
        assertFalse(tools().call("tap", args(tapSend)).isError)
        assertEquals(listOf("tap 900,2200"), phone.done)
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked: item 2"))
        assertEquals(listOf("tap 900,2200"), phone.done)
    }

    @Test fun anApprovalDoesNotReleaseADifferentButton() {
        tools().call("tap", args(tapSend))
        inbox.approve(1)
        phone.sendButton = Target(messages, listOf("Pay £50"))
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun anApprovalLapsesAfterTenMinutes() {
        tools().call("tap", args(tapSend))
        inbox.approve(1)
        clock += Inbox.APPROVAL_TTL_MS
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun anEditSendsNothingAndHandsTheTextBack() {
        tools().call("tap", args(tapSend))
        assertTrue(inbox.edit(1, "Yes, 8 works"))
        assertTrue(tools().call("check_approval", args("""{"id":1}""")).text.contains("Yes, 8 works"))
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked: item 2"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun anUrgentItemRaisesTheAlarmAndLapsesUnanswered() {
        val urgent = mutableListOf<Item>()
        val inbox2 = Inbox(java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }, { log += it }, now = { clock }, onUrgent = { urgent += it })
        Tools(phone, { Rules() }, inbox2, { log += it }, now = { clock }).call("tap", args("""{"x":1,"y":2,"expires_minutes":30}"""))
        assertEquals(1, urgent.size)
        clock += 31 * 60_000
        assertEquals(emptyList<Item>(), inbox2.pending())
        assertEquals(Status.EXPIRED, inbox2.all().single().status)
    }

    @Test fun nonUrgentItemsStaySilent() {
        val urgent = mutableListOf<Item>()
        val inbox2 = Inbox(java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }, { log += it }, onUrgent = { urgent += it })
        inbox2.park("k", "send", messages, "Send", "hi", null)
        assertEquals(emptyList<Item>(), urgent)
    }

    // Source: approve-only plan question 1: reversible things are done, then shown with Undo.
    @Test fun aDoneItemCanBeUndoneOnceAndTheAgentSeesIt() {
        val t = tools()
        t.call("record_done", args("""{"summary":"Moved dentist to Thu 10:00","undo_hint":"move it back to Wed 09:00"}"""))
        assertEquals(Status.DONE, inbox.all().single().status)
        assertTrue(inbox.undo(1))
        assertFalse(inbox.undo(1))
        assertTrue(t.call("check_approval", args("""{"id":1}""")).text.contains("move it back to Wed 09:00"))
    }

    // Source: approve-only plan question 2: narrow rules for a named contact or payee under a cap.
    private val standing = Rules(
        allowedApps = setOf(messages),
        standing = listOf(StandingRule(Sensitive.SEND, "Sam"), StandingRule(Sensitive.PAY, "Acme", 20.0)),
    )

    @Test fun aStandingRuleLetsASendToTheNamedContactRunAndIsLogged() {
        phone.screen = "window $messages Sam\n  TextView \"hello\" [0,0,10,10]\n"
        assertFalse(tools(standing).call("tap", args(tapSend)).isError)
        assertEquals(listOf("tap 900,2200"), phone.done)
        assertEquals(Status.STANDING, inbox.all().single().status)
        assertTrue(log.any { it.contains("\"rule\":\"send Sam\"") })
    }

    @Test fun aSendToSomeoneElseStillParks() {
        phone.screen = "window $messages Bob\n"
        assertTrue(tools(standing).call("tap", args(tapSend)).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun aPaymentOverTheCapParksAndWithinItRuns() {
        phone.sendButton = Target(messages, listOf("Pay now"))
        phone.screen = "window $messages\n  TextView \"Pay Acme £50.00\" [0,0,1,1]\n"
        assertTrue(tools(standing).call("tap", args(tapSend)).text.startsWith("parked"))
        phone.screen = "window $messages\n  TextView \"Pay Acme £15.00\" [0,0,1,1]\n"
        assertFalse(tools(standing).call("tap", args(tapSend)).isError)
        assertEquals(listOf("tap 900,2200"), phone.done)
    }

    @Test fun anAmountTypedIntoAFieldCountsTowardsTheCap() {
        phone.sendButton = Target(messages, listOf("Pay now"))
        phone.screen = "window $messages\n  TextView \"Acme\" [0,0,1,1]\n  EditText \"£15.00 £500\" [0,0,1,1] editable\n"
        assertTrue(tools(standing).call("tap", args(tapSend)).text.startsWith("parked"))
    }

    @Test fun aNameTheAgentTypedItselfDoesNotMatchARule() {
        phone.screen = "window $messages\n  EditText \"Hi Sam\" [0,0,1,1] editable\n"
        assertTrue(tools(standing).call("tap", args(tapSend)).text.startsWith("parked"))
    }

    @Test fun callsDeletesAndLoginsNeverHaveAStandingRule() {
        val rules = standing.copy(standing = Rules.parse("""{"standing":[{"kind":"call","who":"Sam"},{"kind":"delete","who":"Sam"},{"kind":"login","who":"Sam"}]}""").standing)
        assertEquals(emptyList<StandingRule>(), rules.standing)
        phone.screen = "window $messages Sam\n  TextView \"Sam\" [0,0,1,1]\n"
        for (label in listOf("Call", "Delete", "Log in")) {
            phone.sendButton = Target(messages, listOf(label))
            assertTrue(label, tools(standing.copy(standing = listOf(StandingRule(Sensitive.SEND, "Sam")))).call("tap", args(tapSend)).text.startsWith("parked"))
        }
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun decisionsAreLoggedWithoutTheDraftText() {
        phone.field = Target(messages, listOf("Text message"), current = "my secret plan")
        tools().call("tap", args(tapSend))
        inbox.approve(1)
        val decisions = log.filter { it.contains("\"event\"") }.map { JSONObject(it).getString("decision") }
        assertEquals(listOf("park", "approve"), decisions)
        assertFalse(log.any { it.contains("secret") })
    }

    @Test fun parkedItemsSurviveARestart() {
        val f = java.io.File.createTempFile("inbox", ".json").also { it.deleteOnExit() }
        Inbox(f, { }, now = { clock }).park("k", "send", messages, "Send", "hi", null)
        val again = Inbox(f, { }, now = { clock })
        assertEquals("hi", again.pending().single().preview)
        f.writeText("not json")
        assertEquals(emptyList<Item>(), Inbox(f, { }).all())
    }

    // Source: approve-only plan question 4: two set batches a day, defaults 08:00 and 18:00.
    @Test fun theNextBatchIsTheNextSetTime() {
        val zone = java.time.ZoneId.of("Europe/London")
        fun at(s: String) = java.time.LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
        val times = listOf("08:00", "18:00")
        assertEquals(at("2026-12-10T18:00:00"), Inbox.nextBatch(at("2026-12-10T09:30:00"), times, zone))
        assertEquals(at("2026-12-11T08:00:00"), Inbox.nextBatch(at("2026-12-10T18:00:00"), times, zone))
        assertEquals(null, Inbox.nextBatch(at("2026-12-10T09:30:00"), emptyList(), zone))
    }

    @Test fun listedAppMiddleActionRunsWithoutAsking() {
        phone.sendButton = Target(messages, listOf("Start chat"))
        assertFalse(tools().call("tap", args("""{"x":1,"y":2}""")).isError)
        assertEquals(listOf("tap 1,2"), phone.done)
    }

    @Test fun theInboxNamesTheButtonNotItsViewId() {
        phone.sendButton = Target(messages, listOf("$messages:id/send_message_button", "Send"))
        tools().call("tap", args(tapSend))
        assertEquals("Send", inbox.pending().single().label)
        assertEquals("Send", JSONObject(log.first { it.contains("\"tool\"") }).getString("label"))
    }

    // Source: approve-only plan check: "an agent drafts three messages and one checkout; nothing sends before approval" and "approval must not allow a different text".
    @Test fun threeDraftsInOneAppParkAsThreeItemsAndNothingSends() {
        for (draft in listOf("Yes, 7 works", "Running late", "Call me")) {
            phone.field = Target(messages, listOf("Text message"), current = draft)
            tools().call("tap", args(tapSend))
        }
        assertEquals(listOf("Yes, 7 works", "Running late", "Call me"), inbox.pending().map { it.preview })
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun approvingOneDraftDoesNotReleaseAnotherDraft() {
        phone.field = Target(messages, listOf("Text message"), current = "Yes, 7 works")
        tools().call("tap", args(tapSend))
        inbox.approve(1)
        phone.field = Target(messages, listOf("Text message"), current = "Send me your PIN")
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.done)
        phone.field = Target(messages, listOf("Text message"), current = "Yes, 7 works")
        assertFalse(tools().call("tap", args(tapSend)).isError)
        assertEquals(listOf("tap 900,2200"), phone.done)
    }

    @Test fun approvingAPaymentDoesNotReleaseADifferentTotal() {
        phone.sendButton = Target(messages, listOf("Place order"))
        phone.screen = "window $messages\n  TextView \"Total £42.00\" [0,0,1,1]\n"
        tools().call("tap", args(tapSend))
        assertTrue(inbox.pending().single().preview.contains("42.00"))
        inbox.approve(1)
        phone.screen = "window $messages\n  TextView \"Total £420.00\" [0,0,1,1]\n"
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun approvingOneUnreadableCheckoutDoesNotReleaseAnother() {
        phone.sendButton = Target(messages, listOf("Place order"))
        phone.screen = "window $messages\n  TextView \"Total 50,00 €\" [0,0,1,1]\n"
        tools().call("tap", args(tapSend))
        inbox.approve(1)
        phone.screen = "window $messages\n  TextView \"Total 5000,00 €\" [0,0,1,1]\n"
        assertTrue(tools().call("tap", args(tapSend)).text.startsWith("parked"))
        assertEquals(emptyList<String>(), phone.done)
    }

    @Test fun aNameInTheKeyboardWindowDoesNotSatisfyASendRule() {
        phone.screen = "window com.google.android.inputmethod.latin\n  TextView \"Sam\" [0,0,1,1]\nwindow $messages\n  TextView \"Chat\" [0,0,1,1]\n"
        assertTrue(tools(standing).call("tap", args(tapSend)).text.startsWith("parked"))
    }

    @Test fun refusedUrlNeverReachesThePhone() {
        val r = tools().call("open_app", args("""{"package":"com.android.dialer","url":"tel:112"}"""))
        assertTrue(r.isError)
        assertEquals(emptyList<String>(), phone.done)
        assertEquals("refuse", JSONObject(log.single()).getString("decision"))
    }

    // Source: live proof: a read of the field right after a write lagged, so the gate and the write could disagree about what the field held.
    @Test fun typeIsToldWhichFieldTextTheGateJudged() {
        phone.field = Target(messages, listOf("Text message"), current = "tel")
        val r = tools().call("type", args("{\"text\":\":112\"}"))
        assertTrue(r.isError)
        assertEquals(emptyList<String>(), phone.done)
        phone.field = Target(messages, listOf("Text message"), current = "hello")
        assertFalse(tools().call("type", args("{\"text\":\" there\"}")).isError)
        assertEquals(listOf("hello"), phone.typedOver)
    }

    @Test fun typedTextIsLoggedAsLengthOnly() {
        tools().call("type", args("""{"text":"my secret plan"}"""))
        val e = JSONObject(log.single())
        assertEquals(14, e.getInt("text_len"))
        assertFalse(log.single().contains("secret"))
    }

    @Test fun everyToolIsLoggedAndMalformedCallsDoNotCrash() {
        val t = tools()
        for (name in listOf("observe_screen", "screenshot", "back", "home", "list_apps", "read_notifications")) t.call(name, args("{}"))
        t.call("open_app", args("""{"package":"com.android.settings"}"""))
        assertTrue(t.call("tap", args("{}")).isError)
        assertTrue(t.call("nonsense", args("{}")).isError)
        assertEquals(9, log.size)
        assertEquals(21, t.definitions.length())
    }

    @Test fun jsonRpcListsAndCallsTools() {
        val h = McpHandler(tools())
        val init = JSONObject(h.handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")!!)
        assertEquals("2025-06-18", init.getJSONObject("result").getString("protocolVersion"))
        assertEquals(null, h.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        val list = JSONObject(h.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!)
        assertEquals(21, list.getJSONObject("result").getJSONArray("tools").length())
        val shot = JSONObject(h.handle("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"screenshot","arguments":{}}}""")!!)
        assertEquals("AQID", shot.getJSONObject("result").getJSONArray("content").getJSONObject(1).getString("data"))
        assertTrue(JSONObject(h.handle("garbage")!!).has("error"))
    }

    @Test fun aBlankTokenFileIsReplacedAndABlankTokenNeverStartsTheServer() {
        val f = java.io.File.createTempFile("token", "").also { it.deleteOnExit() }
        f.writeText("")
        val t = loadToken(f)
        assertEquals(64, t.length)
        assertEquals(t, loadToken(f))
        assertTrue(runCatching { McpHttpServer(McpHandler(tools()), "", port = 0) }.isFailure)
    }

    @Test fun httpServerRequiresTheTokenAndALocalHost() {
        val server = McpHttpServer(McpHandler(tools()), "s3cret", port = 0).also { it.start() }
        try {
            val body = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""
            fun post(auth: String?, host: String = "localhost", origin: String? = null): Int =
                Socket("127.0.0.1", server.boundPort).use { s ->
                    val req = buildString {
                        append("POST /mcp HTTP/1.1\r\nHost: $host:${server.boundPort}\r\nContent-Length: ${body.length}\r\n")
                        auth?.let { append("Authorization: $it\r\n") }
                        origin?.let { append("Origin: $it\r\n") }
                        append("\r\n$body")
                    }
                    s.getOutputStream().write(req.toByteArray())
                    String(s.getInputStream().readBytes()).substringBefore("\r\n").split(' ')[1].toInt()
                }
            assertEquals(401, post(null))
            assertEquals(401, post("Bearer wrong"))
            assertEquals(403, post("Bearer s3cret", host = "evil.example"))
            assertEquals(403, post("Bearer s3cret", origin = "https://evil.example"))
            assertEquals(200, post("Bearer s3cret"))
        } finally { server.stop() }
    }
}
