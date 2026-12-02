package com.example.chord.data.blend

import android.content.Context
import com.example.chord.data.history.HistoryStore
import com.example.chord.data.library.LibraryStore
import kotlin.math.sqrt

/**
 * Turns local listening data into a small [Taste] snapshot.
 *
 * Song score = plays in the last 30 days x4 + plays 31-90 days ago x2
 *              + square root of lifetime plays + 5 if it is in Favourites.
 * What you play now leads. An old obsession still counts, but fades.
 *
 * Songs from this phone's storage are left out: friends cannot play them.
 */
object TasteBuilder {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val MAX_SONGS = 80
    private const val MAX_ARTISTS = 30

    /** Streaming ids only. "local:123" does not match. Same rule as the server. */
    private val SHAREABLE = Regex("[A-Za-z0-9_-]{6,20}")

    private class Row(
        val id: String,
        val title: String,
        val artist: String,
        val thumb: String?,
        val plays: Int,
        val recent: Int,
        var score: Double,
        var favourite: Boolean = false,
    )

    /** Blocking. Call from Dispatchers.IO. */
    fun build(ctx: Context): Taste {
        val app = ctx.applicationContext
        val hist = HistoryStore.get(app).readableDatabase
        val lib = LibraryStore.get(app).readableDatabase
        val now = System.currentTimeMillis()
        val since30 = (now - 30 * DAY_MS).toString()
        val since90 = (now - 90 * DAY_MS).toString()
        val rows = LinkedHashMap<String, Row>()

        // The 400 most played of all time, plus everything played in the last 90 days,
        // so a new favourite is never missed just because it is new.
        hist.rawQuery(
            """SELECT h.videoId, h.title, h.artist, h.thumb, h.playCount,
                      SUM(CASE WHEN l.ts > CAST(? AS INTEGER) THEN 1 ELSE 0 END),
                      COUNT(l.ts)
               FROM play_history h
               LEFT JOIN play_log l ON l.videoId = h.videoId AND l.ts > CAST(? AS INTEGER)
               WHERE h.playCount > 0 AND (
                     h.videoId IN (SELECT videoId FROM play_history ORDER BY playCount DESC, lastPlayed DESC LIMIT 400)
                  OR h.videoId IN (SELECT videoId FROM play_log WHERE ts > CAST(? AS INTEGER)))
               GROUP BY h.videoId""",
            arrayOf(since30, since90, since90),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                if (!SHAREABLE.matches(id)) continue
                val plays = c.getInt(4)
                val last30 = c.getInt(5)
                val older = (c.getInt(6) - last30).coerceAtLeast(0)
                rows[id] = Row(
                    id, c.getString(1), c.getString(2), c.getString(3), plays, last30,
                    score = last30 * 4.0 + older * 2.0 + sqrt(plays.toDouble()),
                )
            }
        }

        lib.rawQuery(
            "SELECT videoId,title,artist,thumb FROM playlist_songs WHERE playlistId=?",
            arrayOf(LibraryStore.FAVOURITES_ID.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                if (!SHAREABLE.matches(id)) continue
                val row = rows.getOrPut(id) {
                    Row(id, c.getString(1), HistoryStore.cleanArtist(c.getString(2)), c.getString(3), 0, 0, 0.0)
                }
                row.score += 5.0
                row.favourite = true
            }
        }

        val ranked = rows.values.sortedWith(compareByDescending<Row> { it.score }.thenBy { it.id })
        val top = ranked.take(MAX_SONGS)
        val max = top.firstOrNull()?.score ?: return Taste(emptyList(), emptyList())

        val songs = top.map {
            TasteSong(
                id = it.id,
                title = it.title,
                artist = it.artist,
                thumb = it.thumb?.takeIf { t -> t.startsWith("https://") },
                weight = it.score / max * 100.0,
                plays = it.plays,
                recent = it.recent,
                favourite = it.favourite,
            )
        }

        val artistScore = HashMap<String, Double>()
        for (r in ranked) {
            val name = r.artist.trim()
            if (name.isNotEmpty()) artistScore[name] = (artistScore[name] ?: 0.0) + r.score
        }
        val topArtists = artistScore.entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(MAX_ARTISTS)
        val artistMax = topArtists.firstOrNull()?.value ?: 1.0

        return Taste(songs, topArtists.map { TasteArtist(it.key, it.value / artistMax * 100.0) })
    }
}
