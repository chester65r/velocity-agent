package com.velocity.agent.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Deprecated inert shell retained only for source compatibility.
 * Automated cross-app field entry is intentionally disabled.
 */
class VelocityAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var activeApprovedPayload: Map<String, String>? = null
        @Volatile var lastDetectedWall: String? = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No accessibility tree inspection, data extraction, or field injection.
    }

    override fun onInterrupt() {}
}
