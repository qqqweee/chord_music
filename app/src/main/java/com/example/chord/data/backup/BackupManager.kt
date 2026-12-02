package com.example.chord.data.backup

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.example.chord.data.history.HistoryStore
import com.example.chord.data.library.LibraryStore
import com.example.chord.data.stats.ListenStatsStore
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * One-file backup of everything the user would hate to lose:
 * playlists, favourites, play history, listening stats, settings, profile, Blend links.
 *
 * File = gzip(JSON). Streamed both ways, so a big play log does not eat memory.
 *
 * Not saved on purpose: YouTube sign-in, Last.fm session, download folder permission
 * (device secrets / permissions that cannot move to another install) and the audio files.
 *
 * Restore is two passes: pass 1 only reads and checks the whole file, pass 2 writes.
 * A broken file therefore never leaves the app half restored.
 */
object BackupManager {
    const val FORMAT = 1
    const val EXT = "chordbak"
    const val MIME = "application/octet-stream"

    private class DbSpec(val name: String, val tables: List<String>, val open: (Context) -> SQLiteDatabase)

    private val DBS = listOf(
        DbSpec("library", listOf("playlists", "playlist_songs")) { LibraryStore.get(it).writableDatabase },
        DbSpec("history", listOf("play_history", "play_log")) { HistoryStore.get(it).writableDatabase },
        DbSpec("stats", listOf("listen", "hourly")) { ListenStatsStore.get(it).writableDatabase },
    )

    /** SharedPreferences files that are backed up. */
    private val PREFS = listOf(
        "chord_settings", "explicit_ids", "search_history", "chord_ui",
        "player_layout_v2", "chord_profile", "chord_blend", "chord_achievements",
    )

    /** Restored as a whole: keys that are not in the backup are removed, not kept. */
    private val REPLACE_PREFS = setOf("chord_blend")

    /** Per device. Would be useless (or harmful) on another install. */
    private val SKIP_KEYS = mapOf("chord_settings" to setOf("lastfm_sk", "lb_token", "download_tree"))

    private val IDENT = Regex("[A-Za-z_][A-Za-z0-9_]*")

    class BackupException(message: String) : Exception(message)

    data class Summary(val rows: Int, val prefs: Int, val createdAt: Long)

    fun fileName(now: Long = System.currentTimeMillis()): String =
        "chord-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(now) + "." + EXT

    // ---- write ---------------------------------------------------------------

    /** Writes the backup to [out] and closes it. Returns how many database rows were saved. */
    fun write(ctx: Context, out: OutputStream): Int {
        var rows = 0
        val app = ctx.applicationContext
        JsonWriter(OutputStreamWriter(GZIPOutputStream(out.buffered()), Charsets.UTF_8)).use { w ->
            w.beginObject()
            w.name("format").value(FORMAT.toLong())
            w.name("createdAt").value(System.currentTimeMillis())
            w.name("app").value(versionName(app))

            w.name("databases").beginObject()
            for (spec in DBS) {
                val db = spec.open(app)
                w.name(spec.name).beginObject()
                for (table in spec.tables) {
                    w.name(table)
                    rows += writeTable(w, db, table)
                }
                w.endObject()
            }
            w.endObject()

            w.name("prefs").beginObject()
            for (file in PREFS) {
                w.name(file).beginObject()
                val skip = SKIP_KEYS[file].orEmpty()
                for ((k, v) in app.getSharedPreferences(file, Context.MODE_PRIVATE).all) {
                    if (k in skip) continue
                    writePref(w, k, v)
                }
                w.endObject()
            }
            w.endObject()
            w.endObject()
        }
        return rows
    }

    private fun writeTable(w: JsonWriter, db: SQLiteDatabase, table: String): Int {
        var n = 0
        db.rawQuery("SELECT * FROM $table", null).use { c ->
            w.beginObject()
            w.name("cols").beginArray()
            c.columnNames.forEach { w.value(it) }
            w.endArray()
            w.name("rows").beginArray()
            while (c.moveToNext()) {
                w.beginArray()
                for (i in 0 until c.columnCount) {
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> w.value(c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> w.value(c.getDouble(i))
                        Cursor.FIELD_TYPE_STRING -> w.value(c.getString(i))
                        else -> w.nullValue()   // NULL and BLOB (no blobs in our tables)
                    }
                }
                w.endArray()
                n++
            }
            w.endArray()
            w.endObject()
        }
        return n
    }

    private fun writePref(w: JsonWriter, key: String, v: Any?) {
        fun typed(t: String, put: JsonWriter.() -> Unit) {
            w.name(key).beginObject(); w.name("t").value(t); w.name("v"); w.put(); w.endObject()
        }
        when (v) {
            is Boolean -> typed("b") { value(v) }
            is Int -> typed("i") { value(v.toLong()) }
            is Long -> typed("l") { value(v) }
            is Float -> if (v.isFinite()) typed("f") { value(v.toDouble()) }
            is String -> typed("s") { value(v) }
            is Set<*> -> typed("ss") { beginArray(); v.forEach { value(it as? String ?: return@forEach) }; endArray() }
        }
    }

    // ---- restore -------------------------------------------------------------

    /**
     * [open] is called twice (check, then apply). Throws [BackupException] with a human message
     * if the file is not a Chord backup. Nothing is changed unless the whole file is good.
     */
    fun restore(ctx: Context, open: () -> InputStream?): Summary {
        val app = ctx.applicationContext
        val check = read(app, open, apply = false)
        read(app, open, apply = true)
        return check
    }

    /** Dry run: reads the whole file, changes nothing. Throws [BackupException] if it is not a good backup. */
    fun check(ctx: Context, open: () -> InputStream?): Summary = read(ctx.applicationContext, open, apply = false)

    private fun read(app: Context, open: () -> InputStream?, apply: Boolean): Summary {
        val stream = open() ?: throw BackupException("Could not open the file")
        val reader = try {
            JsonReader(InputStreamReader(GZIPInputStream(stream.buffered()), Charsets.UTF_8))
        } catch (e: java.io.IOException) {
            runCatching { stream.close() }
            throw BackupException("This is not a Chord backup file")
        }
        var rows = 0
        var prefsCount = 0
        var created = 0L
        var sawFormat = false
        try {
            reader.use { r ->
                if (r.peek() != JsonToken.BEGIN_OBJECT) throw BackupException("This is not a Chord backup file")
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "format" -> {
                            val f = r.nextInt()
                            if (f > FORMAT) throw BackupException("This backup was made by a newer Chord. Update the app first")
                            sawFormat = true
                        }
                        "createdAt" -> created = r.nextLong()
                        "databases" -> {
                            if (!sawFormat) throw BackupException("This is not a Chord backup file")
                            rows += readDatabases(app, r, apply)
                        }
                        "prefs" -> {
                            if (!sawFormat) throw BackupException("This is not a Chord backup file")
                            prefsCount += readPrefs(app, r, apply)
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            // IOException, IllegalStateException, NumberFormatException, MalformedJsonException ...
            throw BackupException("The backup file is damaged")
        }
        if (!sawFormat) throw BackupException("This is not a Chord backup file")
        return Summary(rows, prefsCount, created)
    }

    private fun readDatabases(app: Context, r: JsonReader, apply: Boolean): Int {
        var rows = 0
        r.beginObject()
        while (r.hasNext()) {
            val name = r.nextName()
            val spec = DBS.firstOrNull { it.name == name }
            if (spec == null) { r.skipValue(); continue }
            val db = if (apply) spec.open(app) else null
            db?.beginTransaction()
            try {
                r.beginObject()
                while (r.hasNext()) {
                    val table = r.nextName()
                    if (table !in spec.tables) { r.skipValue(); continue }
                    rows += readTable(r, db, table)
                }
                r.endObject()
                if (db != null && name == "library") ensureFavourites(db)
                db?.setTransactionSuccessful()
            } finally {
                db?.endTransaction()
            }
        }
        r.endObject()
        return rows
    }

    private fun ensureFavourites(db: SQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO playlists(id,name,kind,createdAt) VALUES(?,?,1,?)",
            arrayOf<Any>(LibraryStore.FAVOURITES_ID, "Favourites", System.currentTimeMillis()),
        )
    }

    /** [db] null = dry run: only read and count. */
    private fun readTable(r: JsonReader, db: SQLiteDatabase?, table: String): Int {
        var cols = emptyList<String>()
        var count = 0
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "cols" -> {
                    val list = ArrayList<String>()
                    r.beginArray()
                    while (r.hasNext()) list += r.nextString()
                    r.endArray()
                    if (list.any { !IDENT.matches(it) }) throw BackupException("The backup file is damaged")
                    cols = list
                }
                "rows" -> {
                    // Only keep columns that exist in this version of the table.
                    val known = if (db != null) tableColumns(db, table) else emptySet()
                    val keep = cols.map { db == null || it in known }
                    val use = cols.filterIndexed { i, _ -> keep[i] }
                    val sql = "INSERT OR REPLACE INTO $table(${use.joinToString(",")}) VALUES(${use.joinToString(",") { "?" }})"
                    if (db != null) {
                        if (use.isEmpty()) throw BackupException("The backup file is damaged")
                        db.execSQL("DELETE FROM $table")
                    }
                    r.beginArray()
                    while (r.hasNext()) {
                        val args = ArrayList<Any?>(use.size)
                        var i = 0
                        r.beginArray()
                        while (r.hasNext()) {
                            val v: Any? = when (r.peek()) {
                                JsonToken.NULL -> { r.nextNull(); null }
                                JsonToken.NUMBER -> { val s = r.nextString(); s.toLongOrNull() ?: s.toDouble() }
                                else -> r.nextString()
                            }
                            if (i < keep.size && keep[i]) args += v
                            i++
                        }
                        r.endArray()
                        if (db != null) {
                            if (args.size != use.size) throw BackupException("The backup file is damaged")
                            db.execSQL(sql, args.toTypedArray())
                        }
                        count++
                    }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return count
    }

    private fun tableColumns(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(1)) }
        }

    private fun readPrefs(app: Context, r: JsonReader, apply: Boolean): Int {
        var n = 0
        r.beginObject()
        while (r.hasNext()) {
            val file = r.nextName()
            if (file !in PREFS) { r.skipValue(); continue }
            val skip = SKIP_KEYS[file].orEmpty()
            val edit = if (apply) app.getSharedPreferences(file, Context.MODE_PRIVATE).edit() else null
            if (file in REPLACE_PREFS) edit?.clear()
            r.beginObject()
            while (r.hasNext()) {
                val key = r.nextName()
                var type = ""
                var str: String? = null
                var num = 0.0
                var lng = 0L
                var bool = false
                var set: Set<String> = emptySet()
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "t" -> type = r.nextString()
                        "v" -> when (r.peek()) {
                            JsonToken.BEGIN_ARRAY -> {
                                val s = LinkedHashSet<String>()
                                r.beginArray(); while (r.hasNext()) s += r.nextString(); r.endArray()
                                set = s
                            }
                            JsonToken.BOOLEAN -> bool = r.nextBoolean()
                            JsonToken.NUMBER -> { val s = r.nextString(); lng = s.toLongOrNull() ?: 0L; num = s.toDoubleOrNull() ?: 0.0 }
                            JsonToken.NULL -> r.nextNull()
                            else -> str = r.nextString()
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (key in skip) continue
                n++
                if (edit != null) when (type) {
                    "b" -> edit.putBoolean(key, bool)
                    "i" -> edit.putInt(key, lng.toInt())
                    "l" -> edit.putLong(key, lng)
                    "f" -> edit.putFloat(key, num.toFloat())
                    "s" -> edit.putString(key, str)
                    "ss" -> edit.putStringSet(key, set)
                }
            }
            r.endObject()
            edit?.commit()
        }
        r.endObject()
        return n
    }

    // ---- helpers -------------------------------------------------------------

    /** True when there is nothing worth saving (fresh install). Auto-backup skips then. */
    fun isEmpty(ctx: Context): Boolean {
        val app = ctx.applicationContext
        fun count(db: SQLiteDatabase, sql: String) = db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        return count(LibraryStore.get(app).readableDatabase, "SELECT COUNT(*) FROM playlist_songs") == 0 &&
            count(HistoryStore.get(app).readableDatabase, "SELECT COUNT(*) FROM play_history") == 0
    }

    /** New process so every store re-reads the restored data. */
    fun restartApp(ctx: Context) {
        val app = ctx.applicationContext
        val intent = app.packageManager.getLaunchIntentForPackage(app.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (intent != null) app.startActivity(intent)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun versionName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
}
