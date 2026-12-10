package dev.openuse.agent

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.io.File
import java.security.SecureRandom

/** Hosts the MCP server for as long as the owner keeps the service enabled. */
class AgentAccessibilityService : AccessibilityService() {
    private var server: McpHttpServer? = null

    override fun onServiceConnected() {
        server?.stop()
        val rulesFile = File(filesDir, "rules.json")
        val tools = Tools(
            AndroidPhone(this),
            { Rules.parse(rulesFile.takeIf { it.exists() }?.readText()) },
            NotificationApprover(this),
            FileAuditLog(File(filesDir, "audit.log")),
        )
        try {
            server = McpHttpServer(McpHandler(tools), token()).also { it.start() }
        } catch (e: Exception) {
            Log.e("OpenUse", "MCP server did not start", e)
        }
    }

    // Created once and kept: the Mac reads it over ADB (setup.sh connect) to authenticate.
    private fun token(): String {
        val f = File(filesDir, "token")
        if (!f.exists()) f.writeText(ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) })
        return f.readText()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean { server?.stop(); return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
