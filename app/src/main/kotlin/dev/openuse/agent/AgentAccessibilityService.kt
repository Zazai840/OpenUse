package dev.openuse.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Build 1 only needs the service to exist and be enabled; build 2 adds the tools that use it. */
class AgentAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
