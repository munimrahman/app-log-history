package com.munim.browselog

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Telephony
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads call log, SMS, contacts, photos/screenshots and the last known location straight from
 * Android's own content providers / system services, live, on each dashboard request. These are
 * not copied into our own database: the system already keeps them (location is the one
 * exception: nothing keeps a history of it, so this only ever reports "right now").
 *
 * Every function here returns a JSONObject shaped { "items": [...], "error": null | "..." }
 * instead of silently returning an empty list, because an empty list and "permission denied"
 * used to look identical on the dashboard. "error" is a short explanation. "items" is the
 * array/object of results.
 */
object SystemLogs {

    private fun denied(ctx: Context, perm: String): String? =
        if (ctx.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            "Permission not granted: $perm. Allow it in Settings > Apps > Notes > Permissions."
        } else null

    private fun result(items: JSONArray, error: String? = null): JSONObject {
        val o = JSONObject()
        o.put("items", items)
        o.put("error", error)
        return o
    }

    fun callLog(ctx: Context, limit: Int = 300): JSONObject {
        denied(ctx, Manifest.permission.READ_CALL_LOG)?.let { return result(JSONArray(), it) }
        val out = JSONArray()
        val proj = arrayOf(
            CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION
        )
        try {
            // Plain "<column> DESC/ASC", no LIMIT: several of Android's own content providers
            // (call log and photos included) reject anything past a column + direction in the
            // sortOrder string with "Invalid token LIMIT" - their query validator just doesn't
            // allow it there. Capping rows here, after the cursor comes back, works everywhere.
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI, proj, null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                val typeNames = mapOf(
                    CallLog.Calls.INCOMING_TYPE to "incoming",
                    CallLog.Calls.OUTGOING_TYPE to "outgoing",
                    CallLog.Calls.MISSED_TYPE to "missed",
                    CallLog.Calls.REJECTED_TYPE to "rejected",
                    CallLog.Calls.BLOCKED_TYPE to "blocked"
                )
                while (c.moveToNext() && out.length() < limit) {
                    val o = JSONObject()
                    o.put("id", c.getLong(0))
                    o.put("number", c.getString(1) ?: "")
                    o.put("name", c.getString(2) ?: "")
                    o.put("type", typeNames[c.getInt(3)] ?: "other")
                    o.put("time", c.getLong(4))
                    o.put("duration", c.getLong(5))
                    out.put(o)
                }
            } ?: return result(out, "Call log provider returned nothing (query() was null).")
        } catch (e: SecurityException) {
            Log.w("SystemLogs", "callLog denied at query time", e)
            return result(out, "Denied when reading the call log: ${e.message}")
        } catch (e: Exception) {
            Log.w("SystemLogs", "callLog failed", e)
            return result(out, "Could not read the call log: ${e.message}")
        }
        return result(out)
    }

    fun sms(ctx: Context, limit: Int = 300): JSONObject {
        denied(ctx, Manifest.permission.READ_SMS)?.let { return result(JSONArray(), it) }
        val out = JSONArray()
        val proj = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
            Telephony.Sms.DATE, Telephony.Sms.TYPE
        )
        try {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI, proj, null, null, "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.length() < limit) {
                    val o = JSONObject()
                    o.put("id", c.getLong(0))
                    o.put("address", c.getString(1) ?: "")
                    o.put("body", c.getString(2) ?: "")
                    o.put("time", c.getLong(3))
                    o.put("type", if (c.getInt(4) == Telephony.Sms.MESSAGE_TYPE_INBOX) "received" else "sent")
                    out.put(o)
                }
            }
        } catch (e: Exception) {
            Log.w("SystemLogs", "sms failed", e)
            return result(out, "Could not read SMS: ${e.message}")
        }
        return result(out)
    }

    fun contacts(ctx: Context, limit: Int = 1000): JSONObject {
        denied(ctx, Manifest.permission.READ_CONTACTS)?.let { return result(JSONArray(), it) }
        val out = JSONArray()
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { c ->
                while (c.moveToNext() && out.length() < limit) {
                    val o = JSONObject()
                    o.put("id", c.getLong(0))
                    o.put("name", c.getString(1) ?: "")
                    o.put("number", c.getString(2) ?: "")
                    out.put(o)
                }
            }
        } catch (e: Exception) {
            Log.w("SystemLogs", "contacts failed", e)
            return result(out, "Could not read contacts: ${e.message}")
        }
        return result(out)
    }

    /** The permission name to check for photo access changes by Android version. */
    private fun photoPerm(): String =
        if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    /** Metadata only (id, name, date, is-screenshot) - actual bytes are served one at a time by DashboardServer. */
    fun photos(ctx: Context, limit: Int = 300): JSONObject {
        denied(ctx, photoPerm())?.let { return result(JSONArray(), it) }
        val out = JSONArray()
        val proj = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.RELATIVE_PATH
        )
        try {
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.length() < limit) {
                    val o = JSONObject()
                    val path = c.getString(3) ?: ""
                    o.put("id", c.getLong(0))
                    o.put("name", c.getString(1) ?: "")
                    o.put("time", c.getLong(2) * 1000L)
                    o.put("screenshot", path.contains("Screenshot", ignoreCase = true))
                    out.put(o)
                }
            } ?: return result(out, "MediaStore query() returned null.")
            if (out.length() == 0) {
                // Android 14+'s "Select photos" (partial access) grant still passes the
                // checkSelfPermission(READ_MEDIA_IMAGES) check above as denied in most cases,
                // but on some OEM builds it reports granted while MediaStore only returns the
                // photos the user picked - zero rows there usually means none were picked.
                return result(out, "No photos found. On Android 14+, if you chose \"Select photos\" " +
                    "instead of \"Allow all\", re-open the permission dialog and allow all photos.")
            }
        } catch (e: SecurityException) {
            Log.w("SystemLogs", "photos denied at query time", e)
            return result(out, "Denied when reading photos: ${e.message}")
        } catch (e: Exception) {
            Log.w("SystemLogs", "photos failed", e)
            return result(out, "Could not read photos: ${e.message}")
        }
        return result(out)
    }

    /**
     * The phone's last known location (not a live track): the newest reading either the GPS or
     * the network/WiFi location provider already has cached. Nothing is stored in a database -
     * each dashboard request asks Android for whatever it has right now.
     */
    fun location(ctx: Context): JSONObject {
        val fineOk = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseOk = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fineOk && !coarseOk) {
            return result(JSONArray(), "Permission not granted: location. Allow it in Settings > Apps > Notes > Permissions.")
        }
        try {
            val mgr = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            var best: android.location.Location? = null
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                try {
                    val loc = mgr.getLastKnownLocation(provider) ?: continue
                    if (best == null || loc.time > best!!.time) best = loc
                } catch (e: Exception) {
                }
            }
            val loc = best ?: return result(JSONArray(), "No location fix yet. Open Google Maps once so the phone has a recent fix, then reload.")
            val o = JSONObject()
            o.put("lat", loc.latitude)
            o.put("lng", loc.longitude)
            o.put("accuracy", loc.accuracy)
            o.put("provider", loc.provider ?: "")
            o.put("time", loc.time)
            val arr = JSONArray()
            arr.put(o)
            return result(arr)
        } catch (e: Exception) {
            Log.w("SystemLogs", "location failed", e)
            return result(JSONArray(), "Could not read location: ${e.message}")
        }
    }
}
