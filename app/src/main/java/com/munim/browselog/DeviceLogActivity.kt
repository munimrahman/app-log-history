package com.munim.browselog

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Phase 1 settings screen for the phone-wide logger: turn on the two services that need a
 * system settings screen (Accessibility, Notification access), ask for the runtime permissions
 * the live readers need (call log, SMS, contacts, photos, location), and manually start/stop
 * the LAN dashboard (it also starts itself - see PhoneLogger). Shows each permission one by
 * one so it is obvious which exact one is missing, instead of a single allowed/not-yet line.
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
        title.text = "Device Log (phase 1)"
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
        addButton(root, "Allow call log, SMS, contacts, photos, location") {
            requestPermissions(runtimePerms, REQ_PERMS)
        }
        addButton(root, "Start dashboard") {
            DashboardService.start(this)
            Toast.makeText(this, "Starting\u2026", Toast.LENGTH_SHORT).show()
            root.postDelayed({ refreshStatus() }, 800)
        }
        addButton(root, "Stop dashboard") {
            DashboardService.stop(this)
            refreshStatus()
        }

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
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
        val me = ComponentName(this, ScreenTextService::class.java)
        val accessibilityOn = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
        val notifOn = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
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

    companion object {
        private const val REQ_PERMS = 501
    }
}
