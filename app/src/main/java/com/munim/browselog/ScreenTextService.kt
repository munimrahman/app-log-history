package com.munim.browselog

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reads the visible text of whatever app is in front (any app, not just Brave) and logs it.
 * This is the "screen text" collector for the phone-wide logger: it is a second, separate
 * Accessibility Service from LogService, which keeps doing its own Brave-only job untouched.
 *
 * Debounced the same way as LogService: text is saved only after the screen has been still
 * for 1.5 seconds, and only when it differs from the last thing saved for that app.
 */
class ScreenTextService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingApp = ""
    private var pendingText = ""

    private val save = Runnable {
        val app = pendingApp
        val text = pendingText
        if (app.isEmpty() || text.isBlank()) return@Runnable
        try {
            val db = EventsDb.get(this)
            if (db.lastScreenText(app) != text) {
                db.insertScreenText(System.currentTimeMillis(), app, text)
            }
        } catch (e: Exception) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return // never log our own app's screens
        val root = try {
            rootInActiveWindow
        } catch (ex: Exception) {
            null
        } ?: return

        val text = collectText(root)
        if (text.isBlank()) return

        pendingApp = pkg
        pendingText = text
        handler.removeCallbacks(save)
        handler.postDelayed(save, 1500)
    }

    /** Walks the visible node tree and joins up every piece of text/content-description, capped so one busy screen cannot run away. */
    private fun collectText(root: AccessibilityNodeInfo): String {
        val out = StringBuilder()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var nodes = 0
        while (stack.isNotEmpty() && nodes < 400 && out.length < 8000) {
            val node = stack.removeLast()
            nodes++
            val t = node.text?.toString()?.trim()
            if (!t.isNullOrEmpty()) {
                out.append(t).append('\n')
            } else {
                val d = node.contentDescription?.toString()?.trim()
                if (!d.isNullOrEmpty()) out.append(d).append('\n')
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return out.toString().trim()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(save)
        super.onDestroy()
    }
}
