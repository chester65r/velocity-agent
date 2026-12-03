package com.velocity.agent.service

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.velocity.agent.core.VaultGuardrail

class VelocityAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var activeApprovedPayload: Map<String, String>? = null
        @Volatile var lastDetectedWall: String? = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val rootNode = rootInActiveWindow ?: return
        detectBlockers(rootNode)

        val payload = activeApprovedPayload ?: return
        fillApprovedFields(rootNode, payload)
    }

    private fun detectBlockers(node: AccessibilityNodeInfo) {
        val text = (node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()).lowercase()
        if (text.contains("captcha") || text.contains("turnstile") || text.contains("verify you are human")) {
            lastDetectedWall = "CAPTCHA / Turnstile detected — Owner manual submit required."
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { detectBlockers(it) }
        }
    }

    private fun fillApprovedFields(node: AccessibilityNodeInfo, payload: Map<String, String>) {
        if (node.isEditable) {
            val hint = (node.hintText?.toString().orEmpty() + " " + node.viewIdResourceName.orEmpty()).lowercase()
            val valueToInject = when {
                hint.contains("phone") || hint.contains("mobile") -> VaultGuardrail.LOCKED_PHONE
                hint.contains("name") -> VaultGuardrail.LOCKED_NAME_EN
                hint.contains("city") || hint.contains("location") -> VaultGuardrail.WORK_CITY
                else -> payload.entries.firstOrNull { hint.contains(it.key.lowercase()) }?.value
            }
            if (!valueToInject.isNullOrBlank() && valueToInject != "NEEDS_OWNER") {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, valueToInject)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { fillApprovedFields(it, payload) }
        }
    }

    override fun onInterrupt() {}
}
