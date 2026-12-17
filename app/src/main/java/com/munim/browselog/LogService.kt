package com.munim.browselog

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * Reads Brave's address bar and saves each new address.
 * An address is saved only after it has stayed the same for 1.5 seconds,
 * so redirects and half-loaded pages are skipped.
 */
class LogService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastSaved = ""
    private var pending = ""

    private val save = Runnable {
        val url = pending
        if (url.isNotEmpty() && url != lastSaved) {
            lastSaved = url
            try {
                val id = LogDb.get(this).insert(System.currentTimeMillis(), url)
                if (id > 0) Previewer.enqueue(this, id, url)
            } catch (e: Exception) {
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        lastSaved = try {
            LogDb.get(this).lastUrl() ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (!pkg.startsWith("com.brave.browser")) return
        val url = readUrl(pkg) ?: return
        if (url == pending) return
        pending = url
        handler.removeCallbacks(save)
        handler.postDelayed(save, 1500)
    }

    private fun readUrl(pkg: String): String? {
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return null
        val bar = root.findAccessibilityNodeInfosByViewId("$pkg:id/url_bar").firstOrNull() ?: return null
        // While the bar has focus the user is still typing.
        if (bar.isFocused) return null
        val text = bar.text?.toString()?.trim() ?: return null
        if (text.isEmpty() || text.contains(' ')) return null
        if (!text.contains('.') && !text.contains("://")) return null
        if (text.startsWith("brave://newtab") || text.startsWith("chrome-native://")) return null
        return text
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(save)
        super.onDestroy()
    }
}
