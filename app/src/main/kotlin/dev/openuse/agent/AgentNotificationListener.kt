package dev.openuse.agent

import android.service.notification.NotificationListenerService

/** Build 1 only needs the listener to exist and be allowed; build 2 adds read_notifications. */
class AgentNotificationListener : NotificationListenerService()
