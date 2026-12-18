package com.munim.browselog

import android.content.Context
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads call log, SMS, contacts and photos/screenshots straight from Android's own content
 * providers, live, on each dashboard request. These are not copied into our own database:
 * the system already keeps them, so there is nothing to duplicate or keep in sync.
 */
object SystemLogs {

    fun callLog(ctx: Context, limit: Int = 300): JSONArray {
        val out = JSONArray()
        val proj = arrayOf(
            CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION
        )
        try {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI, proj, null, null, "${CallLog.Calls.DATE} DESC LIMIT $limit"
            )?.use { c ->
                val typeNames = mapOf(
                    CallLog.Calls.INCOMING_TYPE to "incoming",
                    CallLog.Calls.OUTGOING_TYPE to "outgoing",
                    CallLog.Calls.MISSED_TYPE to "missed",
                    CallLog.Calls.REJECTED_TYPE to "rejected",
                    CallLog.Calls.BLOCKED_TYPE to "blocked"
                )
                while (c.moveToNext()) {
                    val o = JSONObject()
                    o.put("id", c.getLong(0))
                    o.put("number", c.getString(1) ?: "")
                    o.put("name", c.getString(2) ?: "")
                    o.put("type", typeNames[c.getInt(3)] ?: "other")
                    o.put("time", c.getLong(4))
                    o.put("duration", c.getLong(5))
                    out.put(o)
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun sms(ctx: Context, limit: Int = 300): JSONArray {
        val out = JSONArray()
        val proj = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
            Telephony.Sms.DATE, Telephony.Sms.TYPE
        )
        try {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI, proj, null, null, "${Telephony.Sms.DATE} DESC LIMIT $limit"
            )?.use { c ->
                while (c.moveToNext()) {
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
        }
        return out
    }

    fun contacts(ctx: Context, limit: Int = 1000): JSONArray {
        val out = JSONArray()
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC LIMIT $limit"
            )?.use { c ->
                while (c.moveToNext()) {
                    val o = JSONObject()
                    o.put("id", c.getLong(0))
                    o.put("name", c.getString(1) ?: "")
                    o.put("number", c.getString(2) ?: "")
                    out.put(o)
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** Metadata only (id, name, date, is-screenshot) - actual bytes are served one at a time by DashboardServer. */
    fun photos(ctx: Context, limit: Int = 300): JSONArray {
        val out = JSONArray()
        val proj = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.RELATIVE_PATH
        )
        try {
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC LIMIT $limit"
            )?.use { c ->
                while (c.moveToNext()) {
                    val o = JSONObject()
                    val path = c.getString(3) ?: ""
                    o.put("id", c.getLong(0))
                    o.put("name", c.getString(1) ?: "")
                    o.put("time", c.getLong(2) * 1000L)
                    o.put("screenshot", path.contains("Screenshot", ignoreCase = true))
                    out.put(o)
                }
            }
        } catch (e: Exception) {
        }
        return out
    }
}
