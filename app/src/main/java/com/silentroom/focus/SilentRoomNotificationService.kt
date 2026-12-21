
package com.silentroom.focus

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

class SilentRoomNotificationService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)

        sbn ?: return

        val packageName = sbn.packageName

        // SilentRoom notifications are always allowed.
        if (packageName == applicationContext.packageName) return

        val prefs = getSharedPreferences(
            PREFS_NAME,
            MODE_PRIVATE
        )

        val allowAllApps = prefs.getBoolean(
            KEY_ALLOW_ALL_APPS,
            false
        )

        val selectedPackages = prefs
            .getStringSet(KEY_BLOCKED_PACKAGES, emptySet())
            ?.toSet() ?: emptySet()

        val excludedPackages = prefs
            .getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())
            ?.toSet() ?: emptySet()

        // Allow All ON: block notifications from launcher apps
        // except individually excluded apps.
        // Allow All OFF: block selected apps only.
        val shouldBlock = if (allowAllApps) {
            packageManager.getLaunchIntentForPackage(packageName) != null &&
                    packageName !in excludedPackages
        } else {
            packageName in selectedPackages
        }

        if (shouldBlock) {
            try {
                cancelNotification(sbn.key)

                Log.d(
                    "SilentRoomNotification",
                    "Notification dismissed: $packageName"
                )

            } catch (e: Exception) {
                Log.e(
                    "SilentRoomNotification",
                    "Could not dismiss notification",
                    e
                )
            }
        }
    }
}
