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
import android.widget.CheckBox
import android.widget.ImageButton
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

    // Select mode: tick rows, then delete them together. There is no "clear everything" button;
    // "All" ticks every row that is currently listed.
    private var selecting = false
    private val selected = HashSet<Long>()
    private lateinit var selBar: LinearLayout
    private lateinit var selCount: TextView
    private lateinit var allBtn: Button
    private lateinit var delBtn: Button
    private lateinit var markBtn: Button
    private lateinit var copyBtn: Button

    private var unlocked = false
    private var authShowing = false
    private var noLockWarning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps the log out of screenshots and the recent apps preview.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        db = LogDb.get(this)

        // Phone-wide logger: ask for whatever runtime permissions are still missing, and make
        // sure the dashboard server is running, every time the app is opened.
        PhoneLogger.ensureStarted(this)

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

        // Settings: the HQ token and which browser "open in browser" uses.
        val settingsBtn = Button(this)
        settingsBtn.text = "Settings"
        settingsBtn.setOnClickListener { showSettings() }

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(settingsBtn)

        // Shown after a long-press. First line: count, All/None, Cancel. Second line: what to do with the ticked rows.
        selBar = LinearLayout(this)
        selBar.orientation = LinearLayout.VERTICAL
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        selCount = TextView(this)
        selCount.textSize = 15f
        allBtn = Button(this)
        allBtn.setOnClickListener {
            if (items.isNotEmpty() && selected.size == items.size) selected.clear()
            else items.forEach { selected.add(it.id) }
            refreshSelection()
        }
        val cancelBtn = Button(this)
        cancelBtn.text = "Cancel"
        cancelBtn.setOnClickListener { setSelecting(false) }
        top.addView(selCount, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(allBtn)
        top.addView(cancelBtn)

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        markBtn = Button(this)
        markBtn.setOnClickListener {
            Hq.bookmarkMany(this, db, selectedVisits()) {
                setSelecting(false)
                reload()
            }
        }
        copyBtn = Button(this)
        copyBtn.text = "Copy"
        copyBtn.setOnClickListener {
            val text = selectedVisits().joinToString("\n") { if (it.url.contains("://")) it.url else "https://" + it.url }
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("urls", text))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        }
        delBtn = Button(this)
        delBtn.setOnClickListener { confirmDelete() }
        for (b in listOf(markBtn, copyBtn, delBtn)) {
            bottom.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        selBar.addView(top)
        selBar.addView(bottom)
        selBar.visibility = View.GONE

        val list = ListView(this)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val v = items[position]
            if (selecting) {
                if (!selected.remove(v.id)) selected.add(v.id)
                refreshSelection()
            } else {
                PagePopup.show(this, db, v) { reload() }
            }
        }
        // Press and hold a row to start selecting. After that a tap on any row ticks or unticks it.
        list.setOnItemLongClickListener { _, _, position, _ ->
            val v = items[position]
            selecting = true
            if (!selected.remove(v.id)) selected.add(v.id)
            refreshSelection()
            true
        }

        content.addView(status)
        content.addView(enableBtn)
        content.addView(row)
        content.addView(selBar)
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
            selecting = false
            selected.clear()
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
        text += if (Hq.isConfigured(this)) "\nHQ bookmarks: ready" else "\nHQ bookmarks: open Settings to add the token"
        if (noLockWarning) text += "\nThis phone has no screen lock, so the log is not locked."
        status.text = text
    }

    private fun reload() {
        items.clear()
        items.addAll(db.query(search.text.toString()))
        // Never delete rows the search has hidden.
        selected.retainAll(items.map { it.id }.toSet())
        adapter.notifyDataSetChanged()
        refreshSelection()
    }

    private fun setSelecting(on: Boolean) {
        selecting = on
        if (!on) selected.clear()
        refreshSelection()
    }

    private fun refreshSelection() {
        selBar.visibility = if (selecting) View.VISIBLE else View.GONE
        val n = selected.size
        selCount.text = "$n selected"
        allBtn.text = if (items.isNotEmpty() && n == items.size) "None" else "All"
        markBtn.text = if (n > 0) "Bookmark ($n)" else "Bookmark"
        markBtn.isEnabled = n > 0
        copyBtn.isEnabled = n > 0
        delBtn.text = if (n > 0) "Delete ($n)" else "Delete"
        delBtn.isEnabled = n > 0
        adapter.notifyDataSetChanged()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (selecting) setSelecting(false) else super.onBackPressed()
    }

    private fun selectedVisits(): List<Visit> = items.filter { it.id in selected }

    private fun showSettings() {
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(arrayOf("HQ token", "Open links in: " + Browsers.chosenLabel(this), "Device Log (phase 1)")) { _, which ->
                when (which) {
                    0 -> Hq.showSettings(this) { refreshStatus() }
                    1 -> Browsers.showPicker(this) { showSettings() }
                    else -> startActivity(Intent(this, DeviceLogActivity::class.java))
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun confirmDelete() {
        val n = selected.size
        if (n == 0) return
        AlertDialog.Builder(this)
            .setTitle(if (n == 1) "Delete 1 entry?" else "Delete $n entries?")
            .setMessage("This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                db.deleteMany(ArrayList(selected))
                setSelecting(false)
                refreshStatus()
                reload()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private class Row(
        val root: LinearLayout,
        val check: CheckBox,
        val bookmark: ImageButton,
        val openOut: ImageButton,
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
        root.gravity = Gravity.CENTER_VERTICAL

        val check = CheckBox(this)
        check.isClickable = false
        check.isFocusable = false
        root.addView(check, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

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

        // Saves this link in HQ. Filled once HQ has it.
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.VERTICAL
        val openOut = ImageButton(this)
        openOut.background = null
        openOut.isFocusable = false
        openOut.contentDescription = "Open in browser"
        openOut.setImageResource(R.drawable.ic_open_in_new)
        openOut.setColorFilter(title.currentTextColor)
        val bookmark = ImageButton(this)
        bookmark.background = null
        bookmark.isFocusable = false
        bookmark.contentDescription = "Bookmark in HQ"
        bookmark.setColorFilter(title.currentTextColor)
        actions.addView(openOut, LinearLayout.LayoutParams(dp(40), dp(40)))
        actions.addView(bookmark, LinearLayout.LayoutParams(dp(40), dp(40)))
        root.addView(actions)
        return Row(root, check, bookmark, openOut, imageBox, image, play, title, summary, meta)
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

            row.check.visibility = if (selecting) View.VISIBLE else View.GONE
            row.check.isChecked = visit.id in selected
            (row.bookmark.parent as View).visibility = if (selecting) View.GONE else View.VISIBLE
            row.openOut.setOnClickListener { Browsers.open(this@MainActivity, visit.url) }
            row.bookmark.setImageResource(if (visit.bookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border)
            // Saving again is fine: HQ keeps one bookmark per link and adds any new tags to it.
            row.bookmark.setOnClickListener {
                Hq.bookmark(this@MainActivity, db, visit) { ok -> if (ok) reload() }
            }
            return row.root
        }
    }
}
