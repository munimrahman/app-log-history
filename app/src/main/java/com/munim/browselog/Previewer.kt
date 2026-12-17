package com.munim.browselog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Html
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Builds the preview card of each saved page, like the link preview in a chat app:
 * title, short description, a picture, and whether the page is a video.
 * The data comes from the page's own `og:` / `twitter:` meta tags.
 *
 * This is the only place the app contacts websites by itself. It asks over https, sends no cookies,
 * reads only the first part of the page, never runs scripts, and keeps one small JPEG per page.
 * Addresses on the local network and plain IP addresses are skipped.
 */
object Previewer {

    private const val PAGE_LIMIT = 131072
    private const val IMAGE_LIMIT = 4 * 1024 * 1024
    private const val THUMB_WIDTH = 480

    private val executor = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val ipv4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val titleTag = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val metaTag = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val attr = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val charsetRe = Regex("""charset=([\w-]+)""", RegexOption.IGNORE_CASE)

    /** Set by the screen that is showing the list, so it can refresh when a preview arrives. */
    @Volatile
    var onChanged: Runnable? = null

    private class Page(val title: String, val summary: String, val imageUrl: String?, val isVideo: Boolean)

    fun enqueue(ctx: Context, id: Long, address: String) {
        val app = ctx.applicationContext
        executor.execute {
            val page: Page?
            var jpeg: ByteArray? = null
            try {
                page = fetchPage(address)
                if (page?.imageUrl != null) {
                    // A missing picture should not lose the title.
                    jpeg = try { fetchThumb(page.imageUrl) } catch (e: Exception) { null }
                }
            } catch (e: Exception) {
                // Network trouble: leave the row alone so it is tried again later.
                return@execute
            }
            try {
                if (jpeg != null) Thumbs.save(app, id, jpeg)
                LogDb.get(app).setPreview(
                    id, page?.title ?: "", page?.summary ?: "", jpeg != null, page?.isVideo ?: false
                )
            } catch (e: Exception) {
                return@execute
            }
            val cb = onChanged
            if (cb != null && page != null) ui.post(cb)
        }
    }

    /** Page address with a scheme, or null when it should not be fetched. */
    fun pageUrl(address: String): String? {
        val a = address.trim()
        val full = if (a.contains("://")) a else "https://$a"
        if (!full.startsWith("https://")) return null
        return if (allowedHost(full)) full else null
    }

    private fun allowedHost(full: String): Boolean {
        val host = try {
            URL(full).host.lowercase()
        } catch (e: Exception) {
            return false
        }
        if (!host.contains('.') || host.endsWith(".local") || host.endsWith(".localhost")) return false
        return !(ipv4.matches(host) || host.contains(':'))
    }

    private fun open(url: String, accept: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) BrowseLog")
        conn.setRequestProperty("Accept", accept)
        return conn
    }

    /** Reads at most [limit] bytes. A cut-off or broken tail is fine if the start arrived. */
    private fun readSome(conn: HttpURLConnection, limit: Int): ByteArray {
        val buf = ByteArray(limit)
        var n = 0
        try {
            conn.inputStream.use { input ->
                while (n < buf.size) {
                    val r = input.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
            }
        } catch (e: IOException) {
            if (n == 0) throw e
        }
        return buf.copyOf(n)
    }

    /** Null when the page answered but has nothing to show. Throws on network trouble. */
    private fun fetchPage(address: String): Page? {
        val full = pageUrl(address) ?: return null
        youtubeId(full)?.let { id -> youtube(id)?.let { return it } }
        val conn = open(full, "text/html")
        try {
            val code = conn.responseCode
            if (code == 429 || code >= 500) throw IOException("busy")
            val type = conn.contentType ?: ""
            if (code !in 200..299 || !type.contains("html", ignoreCase = true)) return null
            val charset = charsetRe.find(type)?.groupValues?.get(1)
                ?.let { try { charset(it) } catch (e: Exception) { null } }
                ?: Charsets.UTF_8
            val html = String(readSome(conn, PAGE_LIMIT), charset)

            val meta = HashMap<String, String>()
            for (tag in metaTag.findAll(html)) {
                var key: String? = null
                var content: String? = null
                for (m in attr.findAll(tag.value)) {
                    val name = m.groupValues[1].lowercase()
                    val value = m.groupValues[2].ifEmpty { m.groupValues[3] }
                    if (name == "property" || name == "name") key = value.lowercase()
                    if (name == "content") content = value
                }
                if (key != null && content != null && !meta.containsKey(key)) meta[key] = content
            }

            val title = clean(meta["og:title"] ?: meta["twitter:title"] ?: titleTag.find(html)?.groupValues?.get(1))
            val summary = clean(meta["og:description"] ?: meta["twitter:description"] ?: meta["description"])
            val image = meta["og:image"] ?: meta["og:image:secure_url"] ?: meta["og:image:url"]
                ?: meta["twitter:image"] ?: meta["twitter:image:src"]
            val type0 = (meta["og:type"] ?: "").lowercase()
            val isVideo = type0.startsWith("video") || meta.containsKey("og:video") ||
                meta.containsKey("og:video:url") || meta.containsKey("og:video:secure_url") ||
                meta["twitter:card"] == "player"

            val imageUrl = image?.let { resolve(full, Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString().trim()) }
            if (title.isEmpty() && summary.isEmpty() && imageUrl == null) return null
            return Page(title.take(200), summary.take(300), imageUrl, isVideo)
        } finally {
            conn.disconnect()
        }
    }

    private val videoId = Regex("^[A-Za-z0-9_-]{11}$")

    /** The video id when [full] is a YouTube video (watch, youtu.be, shorts, live, embed), else null. */
    private fun youtubeId(full: String): String? {
        val uri = android.net.Uri.parse(full)
        val host = (uri.host ?: return null).lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
        val segs = uri.pathSegments
        val id = when {
            host == "youtu.be" -> segs.firstOrNull()
            host == "youtube.com" && segs.firstOrNull() == "watch" -> uri.getQueryParameter("v")
            host == "youtube.com" && segs.size >= 2 && segs[0] in setOf("shorts", "live", "embed") -> segs[1]
            else -> null
        }
        return if (id != null && videoId.matches(id)) id else null
    }

    /**
     * YouTube's own oEmbed answer gives the title and channel without scripts or the consent page.
     * The picture is the video's standard thumbnail. Null means "use the normal way".
     */
    private fun youtube(id: String): Page? {
        val watch = "https://www.youtube.com/watch?v=$id"
        val api = "https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode(watch, "UTF-8")
        val conn = open(api, "application/json")
        try {
            val code = conn.responseCode
            if (code == 429 || code >= 500) throw IOException("busy")
            if (code != 200) return null
            val json = JSONObject(String(readSome(conn, 65536), Charsets.UTF_8))
            val title = clean(json.optString("title"))
            val channel = clean(json.optString("author_name"))
            if (title.isEmpty()) return null
            return Page(title.take(200), if (channel.isEmpty()) "YouTube" else "$channel  \u00B7  YouTube",
                "https://i.ytimg.com/vi/$id/mqdefault.jpg", true)
        } finally {
            conn.disconnect()
        }
    }

    private fun clean(raw: String?): String {
        if (raw == null) return ""
        return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Makes the picture address absolute and https; null if it should not be fetched. */
    private fun resolve(base: String, ref: String): String? {
        if (ref.isEmpty()) return null
        return try {
            var abs = URL(URL(base), ref).toString()
            if (abs.startsWith("http://")) abs = "https://" + abs.removePrefix("http://")
            if (abs.startsWith("https://") && allowedHost(abs)) abs else null
        } catch (e: Exception) {
            null
        }
    }

    /** Downloads the picture and returns a small JPEG, or null if it is not a usable image. */
    private fun fetchThumb(imageUrl: String): ByteArray? {
        val conn = open(imageUrl, "image/*")
        val bytes: ByteArray
        try {
            val type = conn.contentType ?: ""
            if (conn.responseCode !in 200..299 || !type.startsWith("image/")) return null
            bytes = readSome(conn, IMAGE_LIMIT)
        } finally {
            conn.disconnect()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= THUMB_WIDTH) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val scale = if (decoded.width > THUMB_WIDTH) THUMB_WIDTH.toFloat() / decoded.width else 1f
        val w = (decoded.width * scale).toInt().coerceAtLeast(1)
        val h = (decoded.height * scale).toInt().coerceAtLeast(1)
        // JPEG has no transparency, so draw on white.
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(Bitmap.createScaledBitmap(decoded, w, h, true), 0f, 0f, null)
        val buf = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 80, buf)
        return buf.toByteArray()
    }
}
