package com.example.chord.data.repository

import com.example.chord.data.explicit.ExplicitStore
import com.example.chord.data.home.HomeRepository
import com.example.chord.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/**
 * Up-next = YouTube Music radio, nothing else.
 *  - Asked WITH your login, so YouTube tailors it to you.
 *  - Songs stay in YouTube's own order. The app adds none and moves none.
 * Anything fails -> caller falls back to the plain radio.
 */
object SmartRadio {
    private val repo by lazy { HomeRepository() }

    suspend fun page(seed: String, token: String?): RadioPage {
        val (songs, next) = fetch(seed, token)
        return RadioPage(songs.filterNot { it.videoId == seed }, next)
    }

    /**
     * Hedged request: ask once, and if no answer in 2.5 s ask again in parallel. First good answer wins, the other is aborted.
     * One slow or stuck connection no longer stalls the queue.
     */
    private suspend fun fetch(seed: String, token: String?): Pair<List<Song>, String?> = coroutineScope {
        val done = CompletableDeferred<Pair<List<Song>, String?>>()
        var failed = 0
        val tries = listOf(0L, 2_500L).map { wait ->
            launch {
                delay(wait)
                runCatching {
                    val root = repo.radio(seed, token).getOrThrow()
                    parseSongs(root) to continuation(root)
                }.onSuccess { done.complete(it) }
                    .onFailure { if (it is CancellationException) throw it; if (++failed == 2) done.completeExceptionally(it) }
            }
        }
        try { done.await() } finally { tries.forEach { it.cancel() } }
    }

    // ---- parse -----------------------------------------------------------------

    private fun parseSongs(root: JSONObject): List<Song> {
        val out = LinkedHashMap<String, Song>()
        fun runs(o: JSONObject?): String {
            val a = o?.optJSONArray("runs") ?: return ""
            return (0 until a.length()).joinToString("") { a.optJSONObject(it)?.optString("text").orEmpty() }.trim()
        }
        fun walk(n: Any?) {
            when (n) {
                is JSONObject -> {
                    n.optJSONObject("playlistPanelVideoRenderer")?.let { r ->
                        val id = r.optString("videoId")
                        val title = runs(r.optJSONObject("title"))
                        if (id.isNotBlank() && title.isNotBlank() && id !in out) {
                            val by = runs(r.optJSONObject("longBylineText")).ifBlank { runs(r.optJSONObject("shortBylineText")) }
                            val th = r.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                            val url = th?.optJSONObject(th.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() }
                            ExplicitStore.mark(id, r)
                            out[id] = Song(title, by, id, url)
                        }
                    }
                    // "counterpart" = the other version (video / audio) of the same song. Not a queue entry.
                    n.keys().forEach { if (it != "counterpart") walk(n.opt(it)) }
                }
                is JSONArray -> for (i in 0 until n.length()) walk(n.opt(i))
            }
        }
        walk(root)
        return out.values.toList()
    }

    private fun continuation(n: Any?): String? = when (n) {
        is JSONObject ->
            (n.optJSONObject("nextRadioContinuationData") ?: n.optJSONObject("nextContinuationData"))
                ?.optString("continuation")?.takeIf { it.isNotBlank() }
                ?: n.keys().asSequence().firstNotNullOfOrNull { continuation(n.opt(it)) }
        is JSONArray -> (0 until n.length()).firstNotNullOfOrNull { continuation(n.opt(it)) }
        else -> null
    }
}
