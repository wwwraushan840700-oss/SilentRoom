
package com.silentroom.focus

import android.util.Log
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import java.util.Calendar

const val KEY_SCHEDULE_ENABLED = "schedule_enabled"

class FocusAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    private var currentForegroundPackage: String? = null
    private var activePackage: String? = null
    private var appStartTime = 0L
    private var lockScreenOpen = false

    private val timerRunnable = object : Runnable {
        override fun run() {
            checkAppTimeLimit()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()

        Log.e("SilentRoomDebug", "SERVICE CONNECTED")

        handler.removeCallbacks(timerRunnable)
        handler.post(timerRunnable)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }

        val pkgName = event.packageName?.toString() ?: return

        Log.d("SilentRoomDebug", "APP DETECTED: $pkgName")

        if (pkgName == applicationContext.packageName) {
            return
        }

        if (isTransientSystemPackage(pkgName)) {
            Log.d("SilentRoomDebug", "SYSTEM EVENT IGNORED: $pkgName")
            return
        }

        // Previous app returned after Brain Gate unlock.
        if (pkgName == currentForegroundPackage && lockScreenOpen) {

            lockScreenOpen = false
            activePackage = pkgName
            appStartTime = SystemClock.elapsedRealtime()

            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt("session_solved_$pkgName", 0)
                .apply()

            Log.e(
                "SilentRoomDebug",
                "APP RETURNED: $pkgName | TIMER RESET"
            )

            return
        }

        if (currentForegroundPackage != pkgName) {
            resetPreviousSession()

            currentForegroundPackage = pkgName
            activePackage = null
            appStartTime = 0L
            lockScreenOpen = false
        }
    }

    private fun checkAppTimeLimit() {

        val pkgName = currentForegroundPackage ?: return

        val prefs = getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        if (!isFocusWindowActive(prefs)) {
            activePackage = null
            appStartTime = 0L
            lockScreenOpen = false
            return
        }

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

        // Allow All ON: protect launcher apps except individually OFF apps.
        // Allow All OFF: protect only manually selected apps.
        val isProtected = if (allowAllApps) {
            packageManager.getLaunchIntentForPackage(pkgName) != null &&
                    pkgName !in excludedPackages
        } else {
            pkgName in selectedPackages
        }

        if (!isProtected) {
            if (activePackage == pkgName) {
                resetPreviousSession()
            } else {
                activePackage = null
                appStartTime = 0L
                lockScreenOpen = false
            }
            return
        }

        if (activePackage != pkgName) {
            resetPreviousSession()

            activePackage = pkgName
            appStartTime = SystemClock.elapsedRealtime()
            lockScreenOpen = false
        }

        if (lockScreenOpen) return

        val limitMinutes = prefs
            .getInt("app_limit_$pkgName", 10)
            .coerceIn(1, 180)

        val elapsedTime =
            SystemClock.elapsedRealtime() - appStartTime

        val limitMillis = limitMinutes * 60L * 1000L

        Log.d(
            "SilentRoomDebug",
            "PACKAGE=$pkgName | LIMIT=$limitMinutes | " +
                    "ELAPSED=${elapsedTime / 1000}s"
        )

        if (elapsedTime >= limitMillis) {
            openLockScreen(pkgName)
        }
    }

    private fun openLockScreen(pkgName: String) {

        if (lockScreenOpen) return

        lockScreenOpen = true

        val prefs = getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val lockCount = prefs.getInt(
            "locks_triggered_count",
            0
        )

        prefs.edit()
            .putInt("locks_triggered_count", lockCount + 1)
            .apply()

        try {
            val intent = Intent(
                applicationContext,
                LockActivity::class.java
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("blocked_package", pkgName)
            }

            startActivity(intent)

        } catch (e: Exception) {
            lockScreenOpen = false
            Log.e("SilentRoomDebug", "Could not open LockActivity", e)
        }
    }

    private fun resetPreviousSession() {

        val previousPackage = activePackage ?: return

        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt("session_solved_$previousPackage", 0)
            .apply()

        activePackage = null
        appStartTime = 0L
        lockScreenOpen = false
    }

    private fun isFocusWindowActive(
        prefs: android.content.SharedPreferences
    ): Boolean {

        val scheduleEnabled = prefs.getBoolean(
            KEY_SCHEDULE_ENABLED,
            false
        )

        if (!scheduleEnabled) return true

        val hour = Calendar.getInstance()
            .get(Calendar.HOUR_OF_DAY)

        return hour in 9..16
    }

    private fun isTransientSystemPackage(pkgName: String): Boolean {
        return pkgName == "android" ||
                pkgName == "com.android.systemui" ||
                pkgName == "com.android.permissioncontroller" ||
                pkgName == "com.google.android.permissioncontroller" ||
                pkgName == "com.google.android.inputmethod.latin"
    }

    override fun onInterrupt() {
        // Service interrupted
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerRunnable)
        super.onDestroy()
    }
}
