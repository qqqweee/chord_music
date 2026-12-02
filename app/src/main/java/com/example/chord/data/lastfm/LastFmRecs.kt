package com.example.chord.data.lastfm

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * "Recommended for you", built the way the Last.fm home page feels, from read-only calls.
 * Last.fm has no public recommendations endpoint, so we make our own:
 *   artists  similar to your top artists that you never played
 *   albums   top albums of artists you play, that are not in your charts
 *   tracks   similar to what you played lately, that you never scrobbled
 * Each card gets a [Raw.note] such as "You've scrobbled X before, but not this release".
 */
object LastFmRecs {
    enum class Kind { Artist, Album, Track }

    data class Raw(
        val kind: Kind,
        val title: String,
        val artist: String,
        val listeners: Long,
        val tracks: Int,
        val note: String?,
    )

    suspend fun build(key: String, user: String): List<Raw> = coroutineScope {
        val gate = Semaphore(6)   // be kind to the API
        suspend fun <T> limited(block: suspend () -> T): T = gate.withPermit { block() }

        val top = runCatching { LastFmApi.userTopArtistsCounted(key, user, "6month", 12) }.getOrDefault(emptyList())
        if (top.isEmpty()) return@coroutineScope emptyList()

        val knownArtists = (
            runCatching { LastFmApi.userTopArtists(key, user, "overall", 200) }.getOrDefault(emptyList()) + top.map { it.title }
            ).map { it.lowercase() }.toSet()
        val knownAlbums = runCatching { LastFmApi.userKnownAlbums(key, user) }.getOrDefault(emptySet())
        val recentTop = runCatching { LastFmApi.userTopTracks(key, user, "1month", 30) }.getOrDefault(emptyList())
        val knownTracks = (
            runCatching { LastFmApi.userTopTracks(key, user, "overall", 200) }.getOrDefault(emptyList()) + recentTop
            ).map { LastFmApi.nameKey(it.title, it.artist) }.toSet()

        val seeds = top.take(5)

        // ---- artists
        val similar = seeds.map { seed ->
            async {
                runCatching { limited { LastFmApi.similarArtists(key, seed.title, 8) } }.getOrDefault(emptyList())
                    .map { it to seed.title }
            }
        }.awaitAll().flatten()
            .filter { (name, _) -> name.lowercase() !in knownArtists }
            .distinctBy { it.first.lowercase() }
            .take(10)
        val artistRecs = similar.map { (name, because) ->
            async {
                val st = runCatching { limited { LastFmApi.artistStats(key, name, user) } }.getOrNull()
                Raw(Kind.Artist, name, name, st?.listeners ?: 0L, 0, "Because you listen to $because")
            }
        }

        // ---- albums: yours first (not this release), then from new artists
        val ownAlbums = seeds.take(4).map { seed ->
            async {
                runCatching { limited { LastFmApi.artistTopAlbums(key, seed.title, 8) } }.getOrDefault(emptyList())
                    .filter { LastFmApi.nameKey(it.title, it.artist) !in knownAlbums }
                    .take(2)
                    .map { it to "You've scrobbled ${seed.title} before, but not this release" }
            }
        }
        val newAlbums = similar.take(4).map { (name, because) ->
            async {
                runCatching { limited { LastFmApi.artistTopAlbums(key, name, 3) } }.getOrDefault(emptyList())
                    .take(1).map { it to "Because you listen to $because" }
            }
        }
        val albumPairs = (ownAlbums + newAlbums).awaitAll().flatten()
            .distinctBy { LastFmApi.nameKey(it.first.title, it.first.artist) }
            .take(10)
        val albumRecs = albumPairs.map { (album, note) ->
            async {
                val st = runCatching { limited { LastFmApi.albumStats(key, album, user) } }.getOrNull()
                Raw(Kind.Album, album.title, album.artist, st?.listeners ?: 0L, st?.tracks ?: 0, note)
            }
        }

        // ---- tracks
        val trackPairs = recentTop.take(4).map { t ->
            async {
                runCatching { limited { LastFmApi.similarTracks(key, t.artist, t.title, 8) } }.getOrDefault(emptyList())
                    .filter { LastFmApi.nameKey(it.title, it.artist) !in knownTracks }
                    .take(3)
                    .map { it to t.title }
            }
        }.awaitAll().flatten().distinctBy { LastFmApi.nameKey(it.first.title, it.first.artist) }.take(10)
        val trackRecs = trackPairs.map { (t, because) ->
            async {
                val st = runCatching { limited { LastFmApi.trackStats(key, t.artist, t.title, user) } }.getOrNull()
                val note = if (t.artist.lowercase() in knownArtists) "You've scrobbled ${t.artist} before, but not this track"
                else "Because you play $because"
                Raw(Kind.Track, t.title, t.artist, st?.listeners ?: 0L, 0, note)
            }
        }

        (artistRecs + albumRecs + trackRecs).awaitAll()
    }
}
