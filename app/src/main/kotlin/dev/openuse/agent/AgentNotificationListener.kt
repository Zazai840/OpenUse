package dev.openuse.agent

import android.service.notification.NotificationListenerService

/** Holds the live connection that read_notifications reads from. */
class AgentNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }

    companion object { @Volatile var instance: AgentNotificationListener? = null }
}
