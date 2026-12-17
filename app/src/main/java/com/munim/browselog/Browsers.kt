package com.munim.browselog

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast

/**
 * Opens saved links in an outside browser. By default that is the phone's own default browser
 * (Android Settings > Apps > Default apps). The app can pin a different one; that choice is kept here.
 */
object Browsers {

    private const val PREFS = "browser"
    private const val KEY = "package"

    data class Browser(val pkg: String, val label: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun probe() = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        .addCategory(Intent.CATEGORY_BROWSABLE)

    /** Every installed app that can open a web link, once each, by name. */
    fun installed(ctx: Context): List<Browser> {
        val pm = ctx.packageManager
        return pm.queryIntentActivities(probe(), PackageManager.MATCH_ALL)
            .map { Browser(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.pkg != ctx.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
    }

    /** The pinned browser's package, or "" for the system default. A browser that was uninstalled counts as none. */
    fun chosen(ctx: Context): String {
        val pkg = prefs(ctx).getString(KEY, "") ?: ""
        return if (pkg.isNotEmpty() && installed(ctx).any { it.pkg == pkg }) pkg else ""
    }

    fun chosenLabel(ctx: Context): String {
        val pkg = chosen(ctx)
        return if (pkg.isEmpty()) "System default" else installed(ctx).firstOrNull { it.pkg == pkg }?.label ?: "System default"
    }

    fun open(activity: Activity, address: String) {
        val url = if (address.contains("://")) address else "https://$address"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        val pkg = chosen(activity)
        try {
            if (pkg.isNotEmpty()) intent.setPackage(pkg)
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            if (pkg.isNotEmpty()) {
                intent.setPackage(null)
                try {
                    activity.startActivity(intent)
                    return
                } catch (e2: ActivityNotFoundException) {
                }
            }
            Toast.makeText(activity, "No browser found", Toast.LENGTH_SHORT).show()
        }
    }

    /** Lets the user pick "System default" or one installed browser. */
    fun showPicker(activity: Activity, onDone: () -> Unit = {}) {
        val list = installed(activity)
        val names = arrayOf("System default") + list.map { it.label }
        val current = chosen(activity)
        val checked = if (current.isEmpty()) 0 else list.indexOfFirst { it.pkg == current } + 1
        AlertDialog.Builder(activity)
            .setTitle("Open links in")
            .setSingleChoiceItems(names, checked) { dialog, which ->
                prefs(activity).edit().putString(KEY, if (which == 0) "" else list[which - 1].pkg).apply()
                dialog.dismiss()
                onDone()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
