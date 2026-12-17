package com.munim.browselog

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.ByteArrayInputStream

/** A small built-in list of well known ad and tracking hosts. It is not Brave's blocker. */
object AdBlock {
    private val hosts = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com",
        "adservice.google.com", "google-analytics.com", "googletagmanager.com", "pagead2.googlesyndication.com",
        "amazon-adsystem.com", "adnxs.com", "adsrvr.org", "criteo.com", "criteo.net", "taboola.com",
        "outbrain.com", "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com", "moatads.com",
        "scorecardresearch.com", "quantserve.com", "advertising.com", "adform.net", "smartadserver.com",
        "bidswitch.net", "teads.tv", "media.net", "yieldmo.com", "sharethrough.com", "3lift.com",
        "connect.facebook.net", "hotjar.com", "mixpanel.com", "branch.io", "appsflyer.com", "adjust.com",
        "zedo.com", "revcontent.com", "mgid.com", "popads.net", "propellerads.com", "exoclick.com",
        "adcolony.com", "unityads.unity3d.com", "applovin.com", "ads.twitter.com", "analytics.tiktok.com"
    )

    fun blocks(host: String?): Boolean {
        var h = host?.lowercase() ?: return false
        while (true) {
            if (h in hosts) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }
}

/** Opens a saved link in a popup window on top of the log. */
object PagePopup {

    fun show(activity: Activity, db: LogDb, visit: Visit, onTitle: () -> Unit) {
        val dialog = Dialog(activity)
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val root = LinearLayout(activity)
        root.orientation = LinearLayout.VERTICAL
        val pad = (12 * activity.resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)

        val bar = LinearLayout(activity)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        val label = TextView(activity)
        label.text = visit.title?.takeIf { it.isNotEmpty() } ?: visit.url
        label.maxLines = 2
        label.textSize = 14f
        val close = Button(activity)
        close.text = "Close"
        close.setOnClickListener { dialog.dismiss() }

        // Saves the link in HQ. Filled once HQ has it.
        var marked = visit.bookmarked
        val bookmark = ImageButton(activity)
        bookmark.background = null
        bookmark.setColorFilter(label.currentTextColor)
        bookmark.contentDescription = "Bookmark in HQ"
        fun drawBookmark() = bookmark.setImageResource(if (marked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border)
        drawBookmark()
        // Saving again is fine: HQ keeps one bookmark per link and adds any new tags to it.
        bookmark.setOnClickListener {
            Hq.bookmark(activity, db, visit) { ok ->
                if (ok) {
                    marked = true
                    drawBookmark()
                    onTitle()
                }
            }
        }

        // Opens the link in the browser chosen in Settings (or the phone's default).
        val openOut = ImageButton(activity)
        openOut.background = null
        openOut.setColorFilter(label.currentTextColor)
        openOut.contentDescription = "Open in browser"
        openOut.setImageResource(R.drawable.ic_open_in_new)
        openOut.setOnClickListener { Browsers.open(activity, visit.url) }

        bar.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(openOut, LinearLayout.LayoutParams((48 * activity.resources.displayMetrics.density).toInt(), (48 * activity.resources.displayMetrics.density).toInt()))
        bar.addView(bookmark, LinearLayout.LayoutParams((48 * activity.resources.displayMetrics.density).toInt(), (48 * activity.resources.displayMetrics.density).toInt()))
        bar.addView(close)

        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
        progress.max = 100

        val web = WebView(activity)
        val s = web.settings
        s.javaScriptEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.cacheMode = WebSettings.LOAD_NO_CACHE
        s.setGeolocationEnabled(false)
        s.mediaPlaybackRequiresUserGesture = true
        CookieManager.getInstance().setAcceptCookie(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme
                return scheme != "https" && scheme != "http"
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return if (AdBlock.blocks(request.url.host)) {
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                } else null
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = android.view.View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = android.view.View.GONE
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                // Only the page the user opened, not pages reached from it.
                if (!title.isNullOrBlank() && db.titleOf(visit.id).isNullOrEmpty() && view.url?.let { sameSite(it, visit.url) } == true) {
                    db.setTitle(visit.id, title.trim().take(200))
                    onTitle()
                }
            }
        }

        root.addView(bar)
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (4 * activity.resources.displayMetrics.density).toInt()))
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            web.stopLoading()
            web.loadUrl("about:blank")
            web.clearHistory()
            web.clearCache(true)
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }

        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.85).toInt())
        web.loadUrl(if (visit.url.contains("://")) visit.url else "https://" + visit.url)
    }

    private fun sameSite(loaded: String, saved: String): Boolean {
        val a = android.net.Uri.parse(loaded).host ?: return false
        val b = android.net.Uri.parse(if (saved.contains("://")) saved else "https://$saved").host ?: return false
        return a == b || a.removePrefix("www.") == b.removePrefix("www.")
    }
}
