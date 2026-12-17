package com.munim.browselog

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Visit(val id: Long, val time: Long, val url: String)

/** The log lives in the app's private storage, which other apps cannot read. */
class LogDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "log.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE visits (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, url TEXT NOT NULL)")
        db.execSQL("CREATE INDEX visits_time ON visits(time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun insert(time: Long, url: String) {
        val values = ContentValues()
        values.put("time", time)
        values.put("url", url)
        writableDatabase.insert("visits", null, values)
    }

    fun lastUrl(): String? {
        readableDatabase.rawQuery("SELECT url FROM visits ORDER BY id DESC LIMIT 1", null).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun query(filter: String): List<Visit> {
        val out = ArrayList<Visit>()
        val sql: String
        val args: Array<String>?
        if (filter.isBlank()) {
            sql = "SELECT id, time, url FROM visits ORDER BY id DESC LIMIT 3000"
            args = null
        } else {
            sql = "SELECT id, time, url FROM visits WHERE url LIKE ? ORDER BY id DESC LIMIT 3000"
            args = arrayOf("%" + filter.trim() + "%")
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(Visit(c.getLong(0), c.getLong(1), c.getString(2)))
            }
        }
        return out
    }

    fun count(): Long {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM visits", null).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    fun delete(id: Long) {
        writableDatabase.delete("visits", "id = ?", arrayOf(id.toString()))
    }

    fun clear() {
        writableDatabase.delete("visits", null, null)
    }

    companion object {
        @Volatile
        private var instance: LogDb? = null

        fun get(ctx: Context): LogDb =
            instance ?: synchronized(this) {
                instance ?: LogDb(ctx.applicationContext).also { instance = it }
            }
    }
}
