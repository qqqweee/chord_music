package com.example.chord.data.local

import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Size
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.chord.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Music files stored on the phone. Songs get id "local:<mediaStoreId>" so the
 * rest of the app (queue, favourites, playlists, stats) treats them like any song.
 */
object LocalMusicRepository {
    const val PREFIX = "local:"

    /** Permission to ask for. Differs by Android version. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
        else android.Manifest.permission.READ_EXTERNAL_STORAGE

    fun isLocal(videoId: String) = videoId.startsWith(PREFIX)

    fun uriOf(videoId: String): Uri =
        ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            videoId.removePrefix(PREFIX).toLongOrNull() ?: -1L,   // bad id = a file that is not found, not a crash
        )

    /**
     * Scans the phone. Cover art is pulled out of each track and saved as
     * a small JPEG in app storage, so every screen (Home, player, notification)
     * can load it like a normal image URL. Next scans reuse the saved files.
     */
    suspend fun load(context: Context): List<Song> = withContext(Dispatchers.IO) {
        class Row(val id: Long, val title: String, val artist: String, val modified: Long)
        val rows = ArrayList<Row>()
        val proj = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DATE_MODIFIED,
        )
        val where = "${MediaStore.Audio.Media.IS_MUSIC}!=0 AND ${MediaStore.Audio.Media.DURATION}>=30000"
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, where, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    rows += Row(
                        c.getLong(0), c.getString(1).orEmpty().ifBlank { "Unknown" },
                        c.getString(2).orEmpty().takeUnless { it == "<unknown>" }.orEmpty(), c.getLong(3),
                    )
                }
            }
        }

        // Art lookup per TRACK (not per album). Many files share album id 0 or a
        // wrong album id, so album cache gave same cover to different songs.
        val dir = File(context.filesDir, "localart").apply { mkdirs() }
        // Delete old album-keyed cache (the bad covers). Run once.
        dir.listFiles()?.filter { it.name.matches(Regex("""\d+\.(jpg|none)""")) }?.forEach { it.delete() }

        val gate = Semaphore(6)
        val art: Map<Long, String?> = coroutineScope {
            rows.map { r ->
                async { r.id to gate.withPermit { trackArt(context, dir, r.id, r.modified, uriOf(PREFIX + r.id)) } }
            }.awaitAll().toMap()
        }
        rows.map { Song(it.title, it.artist, PREFIX + it.id, art[it.id]) }
    }

    /**
     * file:// URI of this track's own cover, or null if it has none. Cached on disk.
     * Key has file id + modified time, so new tags give new art.
     */
    private fun trackArt(context: Context, dir: File, id: Long, modified: Long, track: Uri): String? {
        val jpg = File(dir, "t${id}_$modified.jpg")
        val none = File(dir, "t${id}_$modified.none")
        if (jpg.length() > 0) return Uri.fromFile(jpg).toString()
        if (none.exists()) return null

        // Drop older cache of same track (tags changed).
        dir.listFiles()?.filter { it.name.startsWith("t${id}_") }?.forEach { it.delete() }

        // 1) Cover embedded in this exact file. Same as file manager.
        var bmp: Bitmap? = null
        val r = MediaMetadataRetriever()
        bmp = runCatching {
            r.setDataSource(context, track)
            r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }.getOrNull()
        runCatching { r.release() }

        // 2) No embedded cover: ask system for this track's thumbnail (may use folder cover.jpg).
        if (bmp == null && Build.VERSION.SDK_INT >= 29) {
            bmp = runCatching { context.contentResolver.loadThumbnail(track, Size(800, 800), null) }.getOrNull()
        }

        if (bmp == null) { runCatching { none.createNewFile() }; return null }
        runCatching { jpg.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
        return if (jpg.length() > 0) Uri.fromFile(jpg).toString() else null
    }
}