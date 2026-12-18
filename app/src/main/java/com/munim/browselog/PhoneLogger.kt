package com.munim.browselog

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/**
 * Makes the phone-wide logger "just work" when the app is opened, instead of needing a trip to
 * the Device Log settings screen every time:
 *  - the runtime permissions that Android allows an app to ask for directly (call log, SMS,
 *    contacts, photos) are requested automatically, the first time they are missing.
 *  - the dashboard server is started automatically (it needs no permission of its own).
 *
 * Accessibility and Notification access are NOT handled here: Android only lets the user turn
 * those on from its own Settings screens, for any app, by design, so there is nothing to
 * automate for them. See DeviceLogActivity for those two.
 */
object PhoneLogger {

    private const val REQ_CODE = 7001

    fun runtimePerms(): Array<String> = arrayOf(
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) + if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun missing(activity: Activity): Array<String> =
        runtimePerms().filter {
            activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()

    /** Call once from an activity's onCreate. Asks for whatever is still missing, and starts the server. */
    fun ensureStarted(activity: Activity) {
        val need = missing(activity)
        if (need.isNotEmpty()) {
            activity.requestPermissions(need, REQ_CODE)
        }
        DashboardService.start(activity)
    }

    fun isAccessibilityOn(activity: Activity): Boolean {
        val me = ComponentName(activity, ScreenTextService::class.java)
        return Settings.Secure.getString(activity.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
    }

    fun isNotificationAccessOn(activity: Activity): Boolean =
        Settings.Secure.getString(activity.contentResolver, "enabled_notification_listeners")
            ?.contains(activity.packageName) == true

    /**
     * The one thing that really cannot be automated: Accessibility and Notification access each
     * need one tap in Android's own Settings, by design (no app, this one included, can turn
     * them on for itself). Rather than making the user dig through a settings screen to find
     * that, this asks once, directly, with a button that jumps straight there - one toggle at a
     * time, whichever is still off. Call from an activity's onResume so it reflects whatever the
     * user just did in Settings.
     */
    fun promptSetupIfNeeded(activity: Activity) {
        if (!isAccessibilityOn(activity)) {
            AlertDialog.Builder(activity)
                .setTitle("One-time setup")
                .setMessage("Turn on \"Screen Text\" for DeviceLog in Accessibility settings. " +
                    "Android requires this to be done by hand for every app, for safety.")
                .setPositiveButton("Open Settings") { _, _ ->
                    activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton("Later", null)
                .show()
            return
        }
        if (!isNotificationAccessOn(activity)) {
            AlertDialog.Builder(activity)
                .setTitle("One-time setup")
                .setMessage("Turn on Notification access for DeviceLog. Android requires this to " +
                    "be done by hand for every app, for safety.")
                .setPositiveButton("Open Settings") { _, _ ->
                    activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                .setNegativeButton("Later", null)
                .show()
        }
    }
}
