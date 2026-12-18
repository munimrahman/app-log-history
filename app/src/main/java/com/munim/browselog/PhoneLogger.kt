package com.munim.browselog

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build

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
}
