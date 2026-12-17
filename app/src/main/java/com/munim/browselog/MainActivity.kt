package com.munim.browselog

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var db: LogDb
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var enableBtn: Button
    private lateinit var search: EditText
    private val items = ArrayList<Visit>()
    private val adapter = VisitAdapter()
    private val timeFmt = SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault())

    private var unlocked = false
    private var authShowing = false
    private var noLockWarning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps the log out of screenshots and the recent apps preview.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        db = LogDb.get(this)

        val pad = dp(12)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(pad + b.left, pad + b.top, pad + b.right, b.bottom)
            insets
        }

        status = TextView(this)
        status.textSize = 14f
        status.setPadding(0, 0, 0, dp(8))

        enableBtn = Button(this)
        enableBtn.text = "Turn on logging"
        enableBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        search = EditText(this)
        search.hint = "Search"
        search.isSingleLine = true
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (unlocked) reload()
            }
        })

        val clearBtn = Button(this)
        clearBtn.text = "Clear all"
        clearBtn.setOnClickListener { confirmClear() }

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(clearBtn)

        val list = ListView(this)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> showActions(items[position]) }

        content.addView(status)
        content.addView(enableBtn)
        content.addView(row)
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.visibility = View.INVISIBLE
        setContentView(content)
    }

    override fun onResume() {
        super.onResume()
        if (unlocked) {
            refreshStatus()
            reload()
        } else {
            authenticate()
        }
    }

    override fun onStop() {
        super.onStop()
        // Leaving the app locks it again.
        if (!isChangingConfigurations && !authShowing) {
            unlocked = false
            content.visibility = View.INVISIBLE
        }
    }

    private fun authenticate() {
        if (authShowing) return
        val km = getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isDeviceSecure) {
            noLockWarning = true
            unlock()
            return
        }
        authShowing = true
        val prompt = BiometricPrompt.Builder(this)
            .setTitle("Browse Log")
            .setSubtitle("Unlock to see the log")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(
            CancellationSignal(),
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    authShowing = false
                    unlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    authShowing = false
                    finish()
                }
            }
        )
    }

    private fun unlock() {
        unlocked = true
        content.visibility = View.VISIBLE
        refreshStatus()
        reload()
    }

    private fun isServiceOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val me = ComponentName(this, LogService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun refreshStatus() {
        val on = isServiceOn()
        enableBtn.visibility = if (on) View.GONE else View.VISIBLE
        var text = if (on) {
            "Logging Brave: ON  ·  ${db.count()} saved"
        } else {
            "Logging is OFF. Tap the button, open Browse Log and turn it on."
        }
        if (noLockWarning) text += "\nThis phone has no screen lock, so the log is not locked."
        status.text = text
    }

    private fun reload() {
        items.clear()
        items.addAll(db.query(search.text.toString()))
        adapter.notifyDataSetChanged()
    }

    private fun showActions(visit: Visit) {
        AlertDialog.Builder(this)
            .setTitle(visit.url)
            .setItems(arrayOf("Copy", "Open", "Delete")) { _, which ->
                when (which) {
                    0 -> {
                        val cm = getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("url", visit.url))
                        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        val url = if (visit.url.contains("://")) visit.url else "https://" + visit.url
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (e: Exception) {
                            Toast.makeText(this, "Could not open", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> {
                        db.delete(visit.id)
                        refreshStatus()
                        reload()
                    }
                }
            }
            .show()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Delete the whole log?")
            .setMessage("This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                db.clear()
                refreshStatus()
                reload()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private inner class VisitAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(android.R.layout.simple_list_item_2, parent, false)
            val visit = items[position]
            val t1 = v.findViewById<TextView>(android.R.id.text1)
            t1.text = visit.url
            t1.maxLines = 2
            t1.ellipsize = TextUtils.TruncateAt.END
            v.findViewById<TextView>(android.R.id.text2).text = timeFmt.format(Date(visit.time))
            return v
        }
    }
}
