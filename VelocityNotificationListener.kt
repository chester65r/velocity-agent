package com.velocity.agent.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class VelocityNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile var latestOtpAlert: String? = null
        @Volatile var latestConfirmationAlert: String? = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val extras = sbn?.notification?.extras ?: return
        val title = extras.getString("android.title").orEmpty()
        val text = extras.getCharSequence("android.text")?.toString().orEmpty()
        val combined = "$title: $text"
        val lower = combined.lowercase()

        if (lower.contains("verification code") || lower.contains("security code") || lower.contains("otp")) {
            latestOtpAlert = combined
        }
        if (lower.contains("application received") || lower.contains("thank you for applying") || lower.contains("submitted")) {
            latestConfirmationAlert = combined
        }
    }
}
