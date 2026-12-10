package dev.openuse.agent

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Holds the live connection that read_notifications reads from, and notes each new message or email for the next sweep. */
class AgentNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }

    // A chat app reuses one key for a conversation and re-posts it several times per message, so the id is the key plus a hash of what it says (the text itself is never kept).
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val kind = Sweeps.kind(sbn.notification) ?: return
        val e = sbn.notification.extras
        Sweeps.notes(this).note("${sbn.key}#${listOf(e.getCharSequence("android.title"), e.getCharSequence("android.text")).hashCode()}", kind)
    }

    companion object { @Volatile var instance: AgentNotificationListener? = null }
}
