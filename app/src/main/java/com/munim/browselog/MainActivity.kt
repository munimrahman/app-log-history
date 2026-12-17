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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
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
        list.setOnItemClickListener { _, _, position, _ ->
            PagePopup.show(this, db, items[position]) { reload() }
        }
        list.setOnItemLongClickListener { _, _, position, _ ->
            showActions(items[position])
            true
        }

        content.addView(status)
        content.addView(enableBtn)
        content.addView(row)
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.visibility = View.INVISIBLE
        setContentView(content)
    }

    override fun onResume() {
        super.onResume()
        Previewer.onChanged = Runnable { if (unlocked) reload() }
        if (unlocked) {
            refreshStatus()
            reload()
        } else {
            authenticate()
        }
    }

    override fun onStop() {
        super.onStop()
        Previewer.onChanged = null
        // Leaving the app locks it again.
        if (!isChangingConfigurations && !authShowing) {
            unlocked = false
            content.visibility = View.INVISIBLE
        }
    }

    private fun authenticate() {
        if (authShowing) return
        if (BuildConfig.SKIP_LOCK) {
            unlock()
            return
        }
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
        // Entries saved before titles existed, or whose lookup failed (for example, offline).
        Thread {
            try {
                for (v in db.withoutPreview(100)) Previewer.enqueue(this, v.id, v.url)
            } catch (e: Exception) {
            }
        }.start()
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
            .setTitle(visit.title?.takeIf { it.isNotEmpty() } ?: visit.url)
            .setItems(arrayOf("Copy", "Open in browser", "Delete")) { _, which ->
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

    private class Row(
        val root: LinearLayout,
        val imageBox: FrameLayout,
        val image: ImageView,
        val play: TextView,
        val title: TextView,
        val summary: TextView,
        val meta: TextView
    )

    private val thumbs = object : LruCache<Long, Bitmap>(80) {}

    private fun thumbOf(v: Visit): Bitmap? {
        thumbs.get(v.id)?.let { return it }
        val bmp = BitmapFactory.decodeFile(Thumbs.file(this, v.id).path) ?: return null
        thumbs.put(v.id, bmp)
        return bmp
    }

    private fun newRow(): Row {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.HORIZONTAL
        root.setPadding(0, dp(8), 0, dp(8))

        val imageBox = FrameLayout(this)
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#E5E7EB"))
        bg.cornerRadius = dp(8).toFloat()
        imageBox.background = bg
        imageBox.clipToOutline = true
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        imageBox.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val play = TextView(this)
        play.text = "\u25B6"
        play.textSize = 18f
        play.setTextColor(Color.WHITE)
        play.gravity = Gravity.CENTER
        val badge = GradientDrawable()
        badge.shape = GradientDrawable.OVAL
        badge.setColor(Color.parseColor("#99000000"))
        play.background = badge
        imageBox.addView(play, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        root.addView(imageBox, LinearLayout.LayoutParams(dp(112), dp(84)))

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val title = TextView(this)
        title.textSize = 15f
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.maxLines = 2
        title.ellipsize = TextUtils.TruncateAt.END
        val summary = TextView(this)
        summary.textSize = 12f
        summary.maxLines = 2
        summary.ellipsize = TextUtils.TruncateAt.END
        summary.alpha = 0.75f
        val meta = TextView(this)
        meta.textSize = 11f
        meta.maxLines = 1
        meta.ellipsize = TextUtils.TruncateAt.END
        meta.alpha = 0.55f
        texts.addView(title)
        texts.addView(summary)
        texts.addView(meta)
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = dp(10)
        lp.gravity = Gravity.CENTER_VERTICAL
        root.addView(texts, lp)
        return Row(root, imageBox, image, play, title, summary, meta)
    }

    private inner class VisitAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView?.tag as? Row) ?: newRow().also { it.root.tag = it }
            val visit = items[position]
            val hasTitle = !visit.title.isNullOrEmpty()
            row.title.text = if (hasTitle) visit.title else visit.url
            val hasSummary = !visit.summary.isNullOrEmpty()
            row.summary.visibility = if (hasSummary) View.VISIBLE else View.GONE
            row.summary.text = visit.summary
            row.meta.text = (if (hasTitle) visit.url + "  \u00B7  " else "") + timeFmt.format(Date(visit.time))
            val bmp = if (visit.hasImage) thumbOf(visit) else null
            row.imageBox.visibility = if (bmp != null || visit.isVideo) View.VISIBLE else View.GONE
            row.image.setImageBitmap(bmp)
            // Photos fill the box. Very wide or tall pictures (logos) are shown whole instead of cut.
            val ratio = if (bmp != null) bmp.width.toFloat() / bmp.height else 1f
            row.image.scaleType = if (ratio > 2f || ratio < 0.5f) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            row.play.visibility = if (visit.isVideo) View.VISIBLE else View.GONE
            return row.root
        }
    }
}
