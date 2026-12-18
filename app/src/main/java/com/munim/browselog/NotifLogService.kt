package com.munim.browselog

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Logs every notification from every app (title + text + which app + when) into EventsDb.
 * Needs the user to turn this app on under Settings > Apps > Special access > Notification access.
 */
class NotifLogService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        // Skip this app's own notifications, and ones with no real content (progress bars, etc).
        if (n.packageName == packageName) return
        val extras = n.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString()
        val text = extras.getCharSequence("android.text")?.toString()
            ?: extras.getCharSequence("android.bigText")?.toString()
        if (title.isNullOrBlank() && text.isNullOrBlank()) return
        try {
            EventsDb.get(this).insertNotification(
                System.currentTimeMillis(), n.packageName, title, text
            )
        } catch (e: Exception) {
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {}
}
