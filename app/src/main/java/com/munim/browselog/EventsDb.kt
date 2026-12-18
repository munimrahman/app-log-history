package com.munim.browselog

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class NotifEntry(
    val id: Long,
    val time: Long,
    val app: String,
    val title: String?,
    val text: String?
)

data class ScreenEntry(
    val id: Long,
    val time: Long,
    val app: String,
    val text: String
)

/**
 * Stores notification and on-screen text logs for the phone-wide logger feature.
 * Kept separate from LogDb (Browse Log's own database) so the two features never interfere.
 */
class EventsDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "events.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notifications (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, " +
                "app TEXT NOT NULL, title TEXT, text TEXT)"
        )
        db.execSQL("CREATE INDEX notifications_time ON notifications(time)")

        db.execSQL(
            "CREATE TABLE screen_text (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, " +
                "app TEXT NOT NULL, text TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX screen_text_time ON screen_text(time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun insertNotification(time: Long, app: String, title: String?, text: String?): Long {
        val values = ContentValues()
        values.put("time", time)
        values.put("app", app)
        values.put("title", title)
        values.put("text", text)
        return writableDatabase.insert("notifications", null, values)
    }

    fun insertScreenText(time: Long, app: String, text: String): Long {
        val values = ContentValues()
        values.put("time", time)
        values.put("app", app)
        values.put("text", text)
        return writableDatabase.insert("screen_text", null, values)
    }

    /** Used to skip saving the same screen text twice in a row for the same app. */
    fun lastScreenText(app: String): String? {
        readableDatabase.rawQuery(
            "SELECT text FROM screen_text WHERE app = ? ORDER BY id DESC LIMIT 1", arrayOf(app)
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun notifications(limit: Int = 500): List<NotifEntry> {
        val out = ArrayList<NotifEntry>()
        readableDatabase.rawQuery(
            "SELECT id, time, app, title, text FROM notifications ORDER BY id DESC LIMIT $limit", null
        ).use { c ->
            while (c.moveToNext()) out.add(readNotif(c))
        }
        return out
    }

    fun screenText(limit: Int = 500): List<ScreenEntry> {
        val out = ArrayList<ScreenEntry>()
        readableDatabase.rawQuery(
            "SELECT id, time, app, text FROM screen_text ORDER BY id DESC LIMIT $limit", null
        ).use { c ->
            while (c.moveToNext()) out.add(readScreen(c))
        }
        return out
    }

    fun counts(): Pair<Long, Long> {
        val n = count("notifications")
        val s = count("screen_text")
        return n to s
    }

    private fun count(table: String): Long {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    private fun readNotif(c: Cursor) = NotifEntry(
        c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4)
    )

    private fun readScreen(c: Cursor) = ScreenEntry(
        c.getLong(0), c.getLong(1), c.getString(2), c.getString(3)
    )

    companion object {
        @Volatile
        private var instance: EventsDb? = null

        fun get(ctx: Context): EventsDb =
            instance ?: synchronized(this) {
                instance ?: EventsDb(ctx.applicationContext).also { instance = it }
            }
    }
}
