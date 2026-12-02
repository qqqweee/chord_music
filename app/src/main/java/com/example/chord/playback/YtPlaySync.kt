package com.example.chord.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.example.chord.data.auth.AuthStore
import com.example.chord.data.home.HomeRepository
import com.example.chord.data.local.LocalMusicRepository
import com.example.chord.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tells YouTube Music what you play in Chord, the way its own app does, so the recommendations
 * (Mix 1-6, Supermix, Mixed for you) follow your new listening.
 *
 * How: for a song you really listen to, ask YouTube (signed in) for that song's tracking link and ping it.
 * That ping is what puts a play into your YouTube Music history. This is an UNOFFICIAL endpoint: if YouTube
 * changes it, syncing stops and [status] says why. Nothing else in the app depends on it.
 *
 * Rules:
 *  - only with Settings > YouTube Music > Sync plays on, and signed in;
 *  - only songs from YouTube (not files from the phone);
 *  - a play counts after 30 s, or half the song if it is shorter. Skips send nothing;
 *  - when the song ends or you move on, the real play time is sent too.
 */
object YtPlaySync {
    private const val CPN_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { HomeRepository() }

    private val _status = MutableStateFlow("Nothing sent yet")
    /** Plain-words result of the last attempt. Shown in Settings so you can check it works. */
    val status: StateFlow<String> = _status.asStateFlow()

    /** What belongs to the song that is playing now. */
    private class Play(val id: String, val title: String) {
        val cpn: String = (1..16).map { CPN_CHARS.random() }.joinToString("")
        var playedMs = 0L
        var fetch: Deferred<Result<HomeRepository.PlayTracking?>>? = null
        var tracking: HomeRepository.PlayTracking? = null
        var sent = false
    }

    fun attach(player: Player, svcScope: CoroutineScope) {
        svcScope.launch { track(player) }
    }

    private suspend fun track(player: Player) {
        var gen = 0
        val l = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Same song swapped to a new stream is not a new play. A new song is caught by its id.
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) gen++
            }
        }
        player.addListener(l)
        try {
            var seen = -1
            var play: Play? = null
            var last = SystemClock.elapsedRealtime()
            while (true) {
                delay(1_000)
                val now = SystemClock.elapsedRealtime()
                val dt = (now - last).coerceIn(0L, 2_500L); last = now
                val item = player.currentMediaItem
                if (gen != seen || item?.mediaId != play?.id) {          // new play (also a repeat of the same song)
                    play?.let { finish(it) }
                    seen = gen
                    val id = item?.mediaId
                    play = if (id.isNullOrBlank() || LocalMusicRepository.isLocal(id)) null
                    else Play(id, item?.mediaMetadata?.title?.toString().orEmpty())
                }
                val p = play ?: continue
                if (!AppSettings.ytSync || !AuthStore.signedIn.value || !player.isPlaying) continue
                p.playedMs += dt

                // Fetch the tracking link early, so it is ready when the play counts.
                if (p.fetch == null && p.playedMs >= 3_000) p.fetch = io.async { repo.playTracking(p.id) }

                val d = player.duration
                val need = if (d in 1L..60_000L) d / 2 else 30_000L
                if (!p.sent && p.playedMs >= need) {
                    p.sent = true
                    send(p)
                }
            }
        } finally {
            player.removeListener(l)
        }
    }

    /** The play counted: ping the playback link once. */
    private fun send(p: Play) {
        io.launch {
            val result = withTimeoutOrNull(8_000) { p.fetch?.await() }
            val t = result?.getOrNull()
            p.tracking = t
            if (t == null) {
                val why = if (result == null) "timed out" else result.exceptionOrNull()?.message
                _status.value = "YouTube gave no tracking link for \"${p.title}\"" + (why?.let { " ($it)" } ?: "")
                return@launch
            }
            runCatching { repo.ping(t.playbackUrl, p.cpn) }
                .onSuccess { _status.value = "Sent \"${p.title}\"" }
                .onFailure { _status.value = "Could not send \"${p.title}\": ${it.message}" }
        }
    }

    /** The song ended or you moved on: tell YouTube how long you really listened. Only for plays that counted. */
    private fun finish(p: Play) {
        p.fetch?.cancel()
        val url = p.tracking?.watchtimeUrl ?: return
        if (!p.sent || p.playedMs < 5_000) return
        val sec = p.playedMs / 1000
        io.launch {
            runCatching { repo.ping(url, p.cpn, "&st=0&et=$sec&cmt=$sec&final=1&state=playing") }
        }
    }
}
