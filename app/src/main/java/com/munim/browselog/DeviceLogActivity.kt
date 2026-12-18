package com.munim.browselog

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Phone-wide logger status screen. Everything that Android allows to be automatic already
 * happens on its own (see PhoneLogger: runtime permissions are requested and the dashboard
 * server is started from MainActivity, no buttons needed here for those). All that is left here
 * is the two things Android will only let the user turn on by hand, for any app - Accessibility
 * (Screen Text) and Notification access - plus a status readout for troubleshooting (e.g. which
 * exact permission is still missing if a dashboard tab shows an error).
 *
 * This screen, and everything in this file, is new for the phone-wide logger feature and does
 * not change Browse Log's own MainActivity/LogService flow.
 */
class DeviceLogActivity : Activity() {

    private lateinit var status: TextView

    private val runtimePerms = PhoneLogger.runtimePerms()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)

        val title = TextView(this)
        title.text = "Device Log"
        title.textSize = 20f
        root.addView(title)

        status = TextView(this)
        status.setPadding(0, pad, 0, pad)
        root.addView(status)

        addButton(root, "Turn on Screen Text (Accessibility)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        addButton(root, "Turn on Notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun addButton(parent: LinearLayout, label: String, onClick: () -> Unit) {
        val b = Button(this)
        b.text = label
        b.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = (8 * resources.displayMetrics.density).toInt()
        parent.addView(b, lp)
    }

    private fun refreshStatus() {
        val accessibilityOn = PhoneLogger.isAccessibilityOn(this)
        val notifOn = PhoneLogger.isNotificationAccessOn(this)
        val ip = DashboardService.localIp()

        val lines = StringBuilder()
        lines.append("Screen Text: ").append(if (accessibilityOn) "on" else "off").append('\n')
        lines.append("Notification access: ").append(if (notifOn) "on" else "off").append('\n')
        // Shown one by one, not as a single "allowed/not yet", so it is obvious which exact
        // permission is still missing instead of a vague all-or-nothing line.
        for (p in runtimePerms) {
            val short = p.substringAfterLast('.')
            val ok = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
            lines.append("  ").append(short).append(": ").append(if (ok) "allowed" else "NOT allowed").append('\n')
        }
        if (ip != null) {
            lines.append("Dashboard: http://").append(ip).append(":8090\n")
            lines.append("(open that address in a browser on the same WiFi)")
        } else {
            lines.append("Dashboard: connect to WiFi to get an address")
        }
        status.text = lines.toString()
    }
}
