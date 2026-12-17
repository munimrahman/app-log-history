package com.munim.browselog

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

data class Visit(
    val id: Long,
    val time: Long,
    val url: String,
    val title: String?,
    val summary: String?,
    val hasImage: Boolean,
    val isVideo: Boolean,
    val bookmarked: Boolean
)

/** Thumbnails live next to the database, in the app's private storage. */
object Thumbs {
    private fun dir(ctx: Context) = File(ctx.filesDir, "thumbs")
    fun file(ctx: Context, id: Long) = File(dir(ctx), "$id.jpg")

    fun save(ctx: Context, id: Long, jpeg: ByteArray) {
        dir(ctx).mkdirs()
        file(ctx, id).writeBytes(jpeg)
    }

    fun delete(ctx: Context, id: Long) {
        file(ctx, id).delete()
    }

    fun deleteAll(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
    }
}

/** The log lives in the app's private storage, which other apps cannot read. */
class LogDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "log.db", null, 5) {

    private val app = ctx.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE visits (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, url TEXT NOT NULL, " +
                "title TEXT, summary TEXT, has_image INTEGER NOT NULL DEFAULT 0, is_video INTEGER NOT NULL DEFAULT 0, " +
                "looked INTEGER NOT NULL DEFAULT 0, bookmarked INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX visits_time ON visits(time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE visits ADD COLUMN title TEXT")
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE visits ADD COLUMN summary TEXT")
            db.execSQL("ALTER TABLE visits ADD COLUMN has_image INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE visits ADD COLUMN is_video INTEGER NOT NULL DEFAULT 0")
            // Rows saved before previews had images get looked up again, once.
            db.execSQL("ALTER TABLE visits ADD COLUMN looked INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 5) db.execSQL("ALTER TABLE visits ADD COLUMN bookmarked INTEGER NOT NULL DEFAULT 0")
    }

    /** Returns the id of the new row. */
    fun insert(time: Long, url: String): Long {
        val values = ContentValues()
        values.put("time", time)
        values.put("url", url)
        return writableDatabase.insert("visits", null, values)
    }

    /** Stores a finished lookup. Empty strings mean "the page has none", so it is not asked again. */
    fun setPreview(id: Long, title: String, summary: String, hasImage: Boolean, isVideo: Boolean) {
        val values = ContentValues()
        values.put("title", title)
        values.put("summary", summary)
        values.put("has_image", if (hasImage) 1 else 0)
        values.put("is_video", if (isVideo) 1 else 0)
        values.put("looked", 1)
        writableDatabase.update("visits", values, "id = ?", arrayOf(id.toString()))
    }

    /** Used by the popup, which sees the real page title. */
    fun setTitle(id: Long, title: String) {
        val values = ContentValues()
        values.put("title", title)
        writableDatabase.update("visits", values, "id = ?", arrayOf(id.toString()))
    }

    fun titleOf(id: Long): String? {
        readableDatabase.rawQuery("SELECT title FROM visits WHERE id = ?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    /** Newest rows whose preview has never been looked up. */
    fun withoutPreview(limit: Int): List<Visit> {
        val out = ArrayList<Visit>()
        readableDatabase.rawQuery(
            "SELECT $COLS FROM visits WHERE looked = 0 ORDER BY id DESC LIMIT $limit", null
        ).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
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
            sql = "SELECT $COLS FROM visits ORDER BY id DESC LIMIT 3000"
            args = null
        } else {
            sql = "SELECT $COLS FROM visits WHERE url LIKE ? OR title LIKE ? OR summary LIKE ? ORDER BY id DESC LIMIT 3000"
            val like = "%" + filter.trim() + "%"
            args = arrayOf(like, like, like)
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    private fun read(c: Cursor) = Visit(
        c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4),
        c.getInt(5) == 1, c.getInt(6) == 1, c.getInt(7) == 1
    )

    fun count(): Long {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM visits", null).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    fun delete(id: Long) {
        writableDatabase.delete("visits", "id = ?", arrayOf(id.toString()))
        Thumbs.delete(app, id)
    }

    /** Deletes the chosen entries (and their pictures) in one go. */
    fun deleteMany(ids: Collection<Long>) {
        val w = writableDatabase
        w.beginTransaction()
        try {
            for (id in ids) w.delete("visits", "id = ?", arrayOf(id.toString()))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        for (id in ids) Thumbs.delete(app, id)
    }

    fun setBookmarked(id: Long) {
        val values = ContentValues()
        values.put("bookmarked", 1)
        writableDatabase.update("visits", values, "id = ?", arrayOf(id.toString()))
    }

    companion object {
        private const val COLS = "id, time, url, title, summary, has_image, is_video, bookmarked"

        @Volatile
        private var instance: LogDb? = null

        fun get(ctx: Context): LogDb =
            instance ?: synchronized(this) {
                instance ?: LogDb(ctx.applicationContext).also { instance = it }
            }
    }
}
