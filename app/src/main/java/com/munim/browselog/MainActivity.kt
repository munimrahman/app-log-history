package com.munim.browselog

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Phone-wide logger (DeviceLog): the on-screen app is deliberately blank. Everything this app
 * does - notifications, screen text across all apps, call log, SMS, contacts, photos, location -
 * is only ever viewed through the LAN dashboard (see DashboardService), never shown here. This
 * screen shows nothing by default; a long-press opens the same small settings list the original
 * Browse Log app had (HQ token, which browser links open in, Device Log status), for
 * troubleshooting only.
 *
 * This file only changes on the phone-logger branch. Browse Log's own MainActivity (on main) -
 * with its visit list, search and fingerprint lock - is untouched there.
 */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        // Ask for whatever runtime permissions are still missing, and make sure the dashboard
        // server is running, every time the app is opened.
        PhoneLogger.ensureStarted(this)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.WHITE)
        root.setOnLongClickListener { showSettings(); true }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // Nudge straight to Accessibility/Notification settings, one at a time, until both are
        // on - these are the only two things Android won't let this app (or any app) turn on by
        // itself.
        PhoneLogger.promptSetupIfNeeded(this)
    }

    private fun showSettings() {
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(arrayOf("HQ token", "Open links in: " + Browsers.chosenLabel(this), "Device Log status")) { _, which ->
                when (which) {
                    0 -> Hq.showSettings(this) {}
                    1 -> Browsers.showPicker(this) { showSettings() }
                    else -> startActivity(Intent(this, DeviceLogActivity::class.java))
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
