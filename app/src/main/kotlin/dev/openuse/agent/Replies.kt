package dev.openuse.agent

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle

/** Reads active notifications and answers them through their own reply box, so no app's screen is driven. */
object Replies {
    private fun active() = AgentNotificationListener.instance?.activeNotifications.orEmpty()

    private fun replyInput(n: Notification) =
        n.actions.orEmpty().firstNotNullOfOrNull { a -> a.remoteInputs?.firstOrNull { it.allowFreeFormInput }?.let { a to it } }

    fun notes(): List<Note> = active().sortedByDescending { it.postTime }.map { n ->
        val e = n.notification.extras
        Note(n.key, n.packageName, e.getCharSequence("android.title")?.toString().orEmpty(), e.getCharSequence("android.text")?.toString().orEmpty(),
            replyInput(n.notification) != null, e.getBoolean("android.isGroupConversation"))
    }

    /**
     * Fires the reply box of the notification [key]. It must still be the same app and sender the owner read:
     * a chat app reuses a key for the next message, but a different title means a different conversation.
     */
    fun send(key: String, pkg: String, sender: String, text: String): String? {
        val listener = AgentNotificationListener.instance ?: return "notification access is off"
        val n = active().firstOrNull { it.key == key } ?: return "that notification is gone"
        if (n.packageName != pkg || n.notification.extras.getCharSequence("android.title")?.toString() != sender) return "that notification changed"
        val (action, input) = replyInput(n.notification) ?: return "it no longer has a reply box"
        val results = Intent().also { RemoteInput.addResultsToIntent(arrayOf(input), it, Bundle().apply { putCharSequence(input.resultKey, text) }) }
        return try { action.actionIntent.send(listener, 0, results); null } catch (e: android.app.PendingIntent.CanceledException) { "the app cancelled its reply box" }
    }
}
