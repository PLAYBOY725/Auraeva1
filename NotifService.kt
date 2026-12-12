package com.friday.ai

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Keeps the latest notifications so EVA can read/summarize them. OTP codes are masked. */
class NotifService : NotificationListenerService() {
    companion object {
        private val items = ArrayDeque<String>()
        private val secret = Regex("(?i)(otp|one.time|verification|code|password|pin|cvv)")
        private val digits = Regex("\\d{4,8}")

        fun recent(limit: Int): String = synchronized(items) {
            if (items.isEmpty()) "Koi notification nahi mila (ya notification access OFF hai)."
            else items.toList().takeLast(limit.coerceIn(1, 30)).reversed().joinToString("\n")
        }
    }

    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach { add(it) }
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = add(sbn)

    private fun add(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        var text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        if (secret.containsMatchIn(title + " " + text)) text = digits.replace(text, "****")
        val app = try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (e: Exception) {
            sbn.packageName
        }
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(sbn.postTime))
        synchronized(items) {
            items.addLast("[$time] $app: $title — ${text.take(200)}")
            while (items.size > 50) items.removeFirst()
        }
    }
}
