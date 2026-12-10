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
        override fun observe() = "window"
        override fun screenshot() = Screenshot(byteArrayOf(1, 2, 3), 10, 20)
        override fun targetAt(x: Int, y: Int): Target { onTargetCall?.invoke(); return sendButton }
        override fun focusedField() = field
        override fun tap(x: Int, y: Int) = true.also { done += "tap $x,$y" }
        override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) = true.also { done += "swipe" }
        override fun type(text: String, expectedCurrent: String) = true.also { done += "type"; typedOver += expectedCurrent }
        override fun dismissShade() { done += "dismiss" }
        override fun back() = true.also { done += "back" }
        override fun home() = true.also { done += "home" }
        override fun openApp(pkg: String, url: String?) = true.also { done += "open $pkg $url" }
        override fun listApps() = listOf("com.android.settings" to "Settings")
        override fun notifications() = listOf("com.x | Title | Body")
    }

    private val log = mutableListOf<String>()
    private val phone = FakePhone()
    private var approve = false
    private val asked = mutableListOf<String>()
    private fun tools(rules: Rules = Rules(allowedApps = setOf(messages))) = Tools(
        phone, { rules }, { summary, _ -> asked += summary; approve }, { log += it }, now = { 1_700_000_000_000 },
    )

    private fun args(json: String) = JSONObject(json)

    @Test fun denyDoesNothingAndIsLogged() {
        val r = tools().call("tap", args("""{"x":900,"y":2200}"""))
        assertTrue(r.isError)
        assertEquals(emptyList<String>(), phone.done)
        assertEquals(1, asked.size)
        val e = JSONObject(log.single())
        assertEquals("tap", e.getString("tool")); assertEquals("ask", e.getString("decision"))
        assertEquals("denied", e.getString("approval")); assertEquals("error", e.getString("outcome"))
        assertEquals("Send", e.getString("label"))
    }

    @Test fun approveRunsTheTap() {
        approve = true
        val r = tools().call("tap", args("""{"x":900,"y":2200}"""))
        assertFalse(r.isError)
        assertEquals(listOf("dismiss", "tap 900,2200"), phone.done)
        assertEquals("approved", JSONObject(log.single()).getString("approval"))
    }

    @Test fun approvalIsVoidIfTheScreenChangedWhileWaiting() {
        approve = true
        var calls = 0
        phone.onTargetCall = { if (++calls == 2) phone.sendButton = Target(messages, listOf("Pay £50")) }
        val r = tools().call("tap", args("""{"x":900,"y":2200}"""))
        assertTrue(r.isError)
        assertEquals(listOf("dismiss"), phone.done)
    }

    // Source: live proof on the emulator: approving from the shade left the shade on screen for a moment, so the first re-read saw the system UI.
    @Test fun approvalSurvivesTheShadeStillAnimatingAway() {
        approve = true
        var calls = 0
        val send = phone.sendButton
        phone.onTargetCall = { phone.sendButton = if (++calls == 2) Target("com.android.systemui", listOf("Approve")) else send }
        val r = tools().call("tap", args("{\"x\":900,\"y\":2200}"))
        assertFalse(r.isError)
        assertEquals(listOf("dismiss", "tap 900,2200"), phone.done)
    }

    @Test fun theApprovalNamesTheButtonNotItsViewId() {
        phone.sendButton = Target(messages, listOf("$messages:id/send_message_button", "Send"))
        tools().call("tap", args("""{"x":1,"y":2}"""))
        assertEquals("Send", JSONObject(log.single()).getString("label"))
        assertTrue(asked.single().contains("\"Send\""))
    }

    @Test fun listedAppMiddleActionRunsWithoutAsking() {
        phone.sendButton = Target(messages, listOf("Start chat"))
        assertFalse(tools().call("tap", args("""{"x":1,"y":2}""")).isError)
        assertEquals(emptyList<String>(), asked)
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
        assertEquals(10, t.definitions.length())
    }

    @Test fun jsonRpcListsAndCallsTools() {
        val h = McpHandler(tools())
        val init = JSONObject(h.handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")!!)
        assertEquals("2025-06-18", init.getJSONObject("result").getString("protocolVersion"))
        assertEquals(null, h.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        val list = JSONObject(h.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!)
        assertEquals(10, list.getJSONObject("result").getJSONArray("tools").length())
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
