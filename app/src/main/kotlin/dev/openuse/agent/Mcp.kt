package dev.openuse.agent

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.Executors

/** JSON-RPC for MCP's streamable HTTP transport, answering every POST with a plain JSON body. */
class McpHandler(private val tools: Tools) {
    /** Returns the response body, or null for a notification (HTTP 202, no body). */
    fun handle(body: String): String? {
        val req = try { JSONObject(body) } catch (_: Exception) { return error(null, -32700, "parse error") }
        val id = req.opt("id")
        val method = req.optString("method")
        if (id == null) return null
        return when (method) {
            "initialize" -> reply(id, JSONObject()
                .put("protocolVersion", req.optJSONObject("params")?.optString("protocolVersion")?.takeIf { it in SUPPORTED } ?: SUPPORTED.first())
                .put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", "openuse").put("version", "0.2.0")))
            "ping" -> reply(id, JSONObject())
            "tools/list" -> reply(id, JSONObject().put("tools", tools.definitions))
            "tools/call" -> {
                val p = req.optJSONObject("params") ?: return error(id, -32602, "missing params")
                val r = tools.call(p.optString("name"), p.optJSONObject("arguments") ?: JSONObject())
                val content = JSONArray().put(JSONObject().put("type", "text").put("text", r.text))
                r.image?.let { content.put(JSONObject().put("type", "image").put("mimeType", "image/jpeg").put("data", java.util.Base64.getEncoder().encodeToString(it.jpeg))) }
                reply(id, JSONObject().put("content", content).put("isError", r.isError))
            }
            else -> error(id, -32601, "method not found")
        }
    }

    private fun reply(id: Any, result: JSONObject) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString()
    private fun error(id: Any?, code: Int, msg: String) =
        JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL).put("error", JSONObject().put("code", code).put("message", msg)).toString()

    private companion object { val SUPPORTED = listOf("2025-06-18", "2025-03-26", "2024-11-05") }
}

/**
 * Minimal HTTP/1.1 on loopback only. Any app on the phone can reach loopback, so a bearer token
 * is required; the Host and Origin checks stop a web page in a browser from reaching it too.
 */
class McpHttpServer(private val handler: McpHandler, private val token: String, private val port: Int = 8765) {
    init { require(token.isNotBlank()) { "an empty token would accept any caller" } }

    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    val boundPort: Int get() = server!!.localPort

    fun start() {
        val s = ServerSocket(port, 8, InetAddress.getLoopbackAddress())
        server = s
        Thread({ while (!s.isClosed) try { val c = s.accept(); pool.execute { serve(c) } } catch (_: Exception) { } }, "openuse-mcp").start()
    }

    fun stop() { server?.close(); pool.shutdownNow() }

    private fun serve(socket: Socket) { socket.use {
        socket.soTimeout = 15_000
        val input = socket.getInputStream()
        val out = socket.getOutputStream()
        val head = readHead(input) ?: return
        val lines = head.split("\r\n")
        val (method, path) = lines[0].split(' ').let { it[0] to it.getOrElse(1) { "" } }
        val headers = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        if (len > MAX_BODY) return respond(out, 413, "")
        val body = if (len > 0) readBody(input, len) else ""
        socket.soTimeout = 0

        val host = headers["host"]?.substringBeforeLast(':')
        when {
            host != "localhost" && host != "127.0.0.1" || headers.containsKey("origin") -> respond(out, 403, "")
            !constantTimeEquals(headers["authorization"].orEmpty(), "Bearer $token") -> respond(out, 401, "")
            path != "/mcp" -> respond(out, 404, "")
            method != "POST" -> respond(out, 405, "")
            else -> handler.handle(body)?.let { respond(out, 200, it) } ?: respond(out, 202, "")
        }
    } }

    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (buf.size() < 16_384) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            val a = buf.toByteArray()
            if (a.size >= 4 && a[a.size - 4] == '\r'.code.toByte() && a[a.size - 3] == '\n'.code.toByte() && a[a.size - 2] == '\r'.code.toByte() && a[a.size - 1] == '\n'.code.toByte()) return String(a, 0, a.size - 4)
        }
        return null
    }

    private fun readBody(input: InputStream, len: Int): String {
        val b = ByteArray(len)
        var n = 0
        while (n < len) { val r = input.read(b, n, len - n); if (r < 0) break; n += r }
        return String(b, 0, n, Charsets.UTF_8)
    }

    private fun respond(out: java.io.OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = mapOf(200 to "OK", 202 to "Accepted", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed", 413 to "Payload Too Large")[status]
        out.write("HTTP/1.1 $status $reason\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun constantTimeEquals(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private companion object { const val MAX_BODY = 1_000_000 }
}

/** The access token, created on first use; a file left empty by a crash is replaced, never trusted. */
fun loadToken(file: java.io.File): String {
    file.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val token = ByteArray(32).also(java.security.SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    val tmp = java.io.File(file.path + ".tmp").also { it.writeText(token) }
    check(tmp.renameTo(file)) { "could not save the token" }
    return token
}
