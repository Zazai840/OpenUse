package dev.openuse.agent

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.io.File

/** Hosts the MCP server for as long as the owner keeps the service enabled. */
class AgentAccessibilityService : AccessibilityService() {
    private var server: McpHttpServer? = null

    override fun onServiceConnected() {
        server?.stop()
        // The file is re-read per call, so a changed batch time is picked up by the next call.
        val tools = Tools(
            AndroidPhone(this),
            { Rules.load(filesDir).also { Batches.ensure(this, it) } },
            InboxHolder.get(this),
            FileAuditLog(File(filesDir, "audit.log")),
            planner = AndroidPlanner(this),
        )
        Batches.ensure(this, Rules.load(filesDir))
        Summon.notify(this)
        try {
            server = McpHttpServer(McpHandler(tools), loadToken(File(filesDir, "token"))).also { it.start() }
        } catch (e: Exception) {
            Log.e("OpenUse", "MCP server did not start", e)
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean { server?.stop(); return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
