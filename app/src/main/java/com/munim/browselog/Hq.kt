package com.munim.browselog

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Saves links as bookmarks in HQ (hq.munimrahman.com), the same endpoints WebTune uses:
 * `POST /api/bookmarks` with `{ url, title, savedAt, tags }` and `GET /api/bookmarks/tags` for suggestions.
 * HQ sits behind Cloudflare Access, so each call carries an Access service token (Client ID and Secret).
 * The token is typed into the app once and kept in the app's private storage. It is never part of the
 * source code or the git history.
 */
object Hq {

    private const val BASE = "https://hq.munimrahman.com/api/bookmarks"
    private const val PREFS = "hq"
    private const val KEY_ID = "client_id"
    private const val KEY_SECRET = "client_secret"

    // HQ's own limits (my-hq/src/lib/bookmarks.ts): 1-32 characters each, at most 10 per bookmark.
    private const val MAX_TAGS = 10
    private const val MAX_TAG_LENGTH = 32

    private val executor = Executors.newSingleThreadExecutor()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isConfigured(ctx: Context): Boolean {
        val p = prefs(ctx)
        return !p.getString(KEY_ID, "").isNullOrBlank() && !p.getString(KEY_SECRET, "").isNullOrBlank()
    }

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    /** Asks for the Access service token. Leaving the Secret empty keeps the one already saved. */
    fun showSettings(activity: Activity, onDone: () -> Unit = {}) {
        val p = prefs(activity)
        val pad = dp(activity, 16)
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)

        val note = TextView(activity)
        note.text = "Cloudflare Access service token for hq.munimrahman.com. It stays on this phone."
        note.textSize = 13f

        val idField = EditText(activity)
        idField.hint = "Client ID (ends with .access)"
        idField.setText(p.getString(KEY_ID, ""))
        idField.isSingleLine = true
        idField.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO

        val secretField = EditText(activity)
        secretField.hint = if (isConfigured(activity)) "Client Secret (empty = keep the saved one)" else "Client Secret"
        secretField.isSingleLine = true
        secretField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        secretField.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO

        box.addView(note)
        box.addView(idField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(secretField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val dialog = AlertDialog.Builder(activity)
            .setTitle("HQ bookmarks")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val id = idField.text.toString().trim()
                val secret = secretField.text.toString().trim()
                val editor = p.edit()
                if (id.isNotEmpty()) editor.putString(KEY_ID, id)
                if (secret.isNotEmpty()) editor.putString(KEY_SECRET, secret)
                editor.apply()
                onDone()
            }
            .setNegativeButton("Cancel", null)
            .also { b ->
                if (isConfigured(activity)) {
                    b.setNeutralButton("Remove token") { _, _ ->
                        p.edit().remove(KEY_ID).remove(KEY_SECRET).apply()
                        onDone()
                    }
                }
            }
            .create()
        // The secret must not end up in a screenshot or the recent-apps preview.
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    /** Trimmed, inner spaces collapsed, lowercase: the same rule HQ applies. */
    private fun normalizeTag(tag: String) = tag.trim().replace(Regex("\\s+"), " ").lowercase()

    /** Splits "a, b, c" into clean tags, or returns the reason it cannot be used. */
    private fun parseTags(text: String): Pair<List<String>, String?> {
        val tags = text.split(',', '\n').map { normalizeTag(it) }.filter { it.isNotEmpty() }.distinct()
        val tooLong = tags.firstOrNull { it.length > MAX_TAG_LENGTH }
        if (tooLong != null) return Pair(emptyList(), "A tag can have at most $MAX_TAG_LENGTH characters")
        if (tags.size > MAX_TAGS) return Pair(emptyList(), "At most $MAX_TAGS tags")
        return Pair(tags, null)
    }

    /** Tag names HQ already knows, most used first. Empty on any trouble: suggestions are optional. */
    private fun fetchTagNames(ctx: Context): List<String> {
        val p = prefs(ctx)
        return try {
            val conn = URL("$BASE/tags").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("CF-Access-Client-Id", p.getString(KEY_ID, "") ?: "")
                conn.setRequestProperty("CF-Access-Client-Secret", p.getString(KEY_SECRET, "") ?: "")
                if (conn.responseCode != 200) return emptyList()
                val arr: JSONArray = JSONObject(conn.inputStream.bufferedReader().readText()).getJSONArray("tags")
                (0 until minOf(arr.length(), 30)).map { arr.getJSONObject(it).getString("name") }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Asks for tags (optional). [onChosen] gets the clean list, possibly empty. */
    private fun askTags(activity: Activity, count: Int, onChosen: (List<String>) -> Unit) {
        val pad = dp(activity, 16)
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)

        val field = EditText(activity)
        field.hint = "Tags, separated by commas (optional)"
        field.isSingleLine = true
        field.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        box.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val hint = TextView(activity)
        hint.textSize = 12f
        hint.alpha = 0.6f
        hint.text = "Loading your tags from HQ..."
        hint.setPadding(0, dp(activity, 8), 0, dp(activity, 4))
        box.addView(hint)

        val scroll = HorizontalScrollView(activity)
        scroll.isHorizontalScrollBarEnabled = false
        val chips = LinearLayout(activity)
        chips.orientation = LinearLayout.HORIZONTAL
        scroll.addView(chips)
        box.addView(scroll)

        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (count == 1) "Bookmark in HQ" else "Bookmark $count links in HQ")
            .setView(box)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        // Own click handler, so a bad tag keeps the dialog open instead of closing it.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val (tags, error) = parseTags(field.text.toString())
            if (error != null) {
                Toast.makeText(activity, error, Toast.LENGTH_SHORT).show()
            } else {
                dialog.dismiss()
                onChosen(tags)
            }
        }

        executor.execute {
            val names = fetchTagNames(activity)
            activity.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                hint.text = if (names.isEmpty()) "" else "Your tags (tap to add):"
                for (name in names) {
                    val chip = TextView(activity)
                    chip.text = name
                    chip.textSize = 13f
                    chip.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6))
                    val bg = GradientDrawable()
                    bg.cornerRadius = dp(activity, 16).toFloat()
                    bg.setColor(Color.parseColor("#E5E7EB"))
                    chip.background = bg
                    chip.setTextColor(Color.parseColor("#1F2937"))
                    chip.setOnClickListener {
                        val current = parseTags(field.text.toString()).first
                        if (name !in current) {
                            val base = field.text.toString().trim().trimEnd(',').trim()
                            field.setText(if (base.isEmpty()) name else "$base, $name")
                            field.setSelection(field.text.length)
                        }
                    }
                    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    lp.rightMargin = dp(activity, 6)
                    chips.addView(chip, lp)
                }
            }
        }
    }

    /** HTTP status of the save, or -1 when HQ could not be reached. */
    private fun send(ctx: Context, visit: Visit, tags: List<String>): Int {
        val p = prefs(ctx)
        val url = if (visit.url.contains("://")) visit.url else "https://" + visit.url
        val body = JSONObject()
            .put("url", url)
            .put("title", visit.title ?: "")
            .put("savedAt", System.currentTimeMillis())
        if (tags.isNotEmpty()) body.put("tags", JSONArray(tags))
        return try {
            val conn = URL(BASE).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                // Access answers a bad token with a redirect to a login page. Never follow it.
                conn.instanceFollowRedirects = false
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("CF-Access-Client-Id", p.getString(KEY_ID, "") ?: "")
                conn.setRequestProperty("CF-Access-Client-Secret", p.getString(KEY_SECRET, "") ?: "")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            -1
        }
    }

    private fun describe(code: Int): String = when {
        code == 200 -> "Saved to HQ"
        code == -1 -> "Could not reach HQ"
        code in 300..399 || code == 401 || code == 403 -> "HQ refused the token. Check the Client ID and Secret"
        code == 400 -> "HQ did not accept this link"
        else -> "HQ error ($code)"
    }

    /** True when the token is saved; otherwise opens the token form. */
    private fun ensureToken(activity: Activity): Boolean {
        if (isConfigured(activity)) return true
        Toast.makeText(activity, "Add the HQ token first", Toast.LENGTH_SHORT).show()
        showSettings(activity)
        return false
    }

    /** Asks for tags, then saves one link. [onResult] runs on the main thread with true once HQ has it. */
    fun bookmark(activity: Activity, db: LogDb, visit: Visit, onResult: (Boolean) -> Unit) {
        if (!ensureToken(activity)) {
            onResult(false)
            return
        }
        askTags(activity, 1) { tags ->
            executor.execute {
                val code = send(activity, visit, tags)
                activity.runOnUiThread {
                    if (code == 200) {
                        try {
                            db.setBookmarked(visit.id)
                        } catch (e: Exception) {
                        }
                    }
                    Toast.makeText(activity, describe(code), Toast.LENGTH_SHORT).show()
                    onResult(code == 200)
                }
            }
        }
    }

    /** Asks for tags once, then saves all the links with them. */
    fun bookmarkMany(activity: Activity, db: LogDb, visits: List<Visit>, onDone: () -> Unit) {
        if (visits.isEmpty() || !ensureToken(activity)) return
        askTags(activity, visits.size) { tags ->
            Toast.makeText(activity, "Saving ${visits.size} links...", Toast.LENGTH_SHORT).show()
            executor.execute {
                var saved = 0
                var lastCode = 200
                for (v in visits) {
                    val code = send(activity, v, tags)
                    lastCode = code
                    if (code == 200) {
                        saved++
                        try {
                            db.setBookmarked(v.id)
                        } catch (e: Exception) {
                        }
                    }
                    // A refused token or no network will not get better with the next link.
                    if (code == -1 || code in 300..399 || code == 401 || code == 403) break
                }
                activity.runOnUiThread {
                    val msg = if (saved == visits.size) "Saved $saved to HQ" else "Saved $saved of ${visits.size}. ${describe(lastCode)}"
                    Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                    onDone()
                }
            }
        }
    }
}
