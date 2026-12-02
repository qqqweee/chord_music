package com.example.chord.data.listenbrainz

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * ListenBrainz web API. Free. Needs only your personal user token
 * (listenbrainz.org > your profile > Settings > "User token"). No signer server, no secret.
 */
object ListenBrainzApi {
    const val TOKEN_URL = "https://listenbrainz.org/settings/"
    private const val BASE = "https://api.listenbrainz.org/1"
    private const val UA = "Chord/1.0 (personal music player)"

    /** One finished play. [ts] = unix seconds when the song started. */
    data class Listen(val artist: String, val title: String, val ts: Long, val duration: Int = 0)

    /** HTTP failure. 401 = token refused, 429 = rate limited, 400 = bad entry, 5xx = ListenBrainz busy. */
    class ApiError(val code: Int, message: String) : IOException(message)

    /** Returns the user name the token belongs to. Throws [ApiError] 401 when the token is wrong. */
    suspend fun validate(token: String): String {
        val j = send("$BASE/validate-token", token, null)
        if (!j.optBoolean("valid", false)) throw ApiError(401, "That token is not valid")
        return j.optString("user_name")
    }

    /** "Now playing". Not stored in the history, shows on your profile while the song plays. */
    suspend fun nowPlaying(token: String, artist: String, title: String, duration: Int) {
        val payload = JSONArray().put(JSONObject().put("track_metadata", meta(artist, title, duration)))
        send("$BASE/submit-listens", token, JSONObject().put("listen_type", "playing_now").put("payload", payload))
    }

    /** Scrobbles. One entry = "single", many = "import" (ListenBrainz wants that for batches). */
    suspend fun submit(token: String, items: List<Listen>) {
        require(items.isNotEmpty())
        val payload = JSONArray()
        items.forEach {
            payload.put(JSONObject().put("listened_at", it.ts).put("track_metadata", meta(it.artist, it.title, it.duration)))
        }
        val type = if (items.size == 1) "single" else "import"
        send("$BASE/submit-listens", token, JSONObject().put("listen_type", type).put("payload", payload))
    }

    private fun meta(artist: String, title: String, duration: Int): JSONObject {
        val extra = JSONObject().put("submission_client", "Chord").put("media_player", "Chord")
        if (duration > 0) extra.put("duration", duration)
        return JSONObject().put("artist_name", artist).put("track_name", title).put("additional_info", extra)
    }

    /** GET when [body] is null, else POST json. */
    private suspend fun send(url: String, token: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        val onCancel = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
            ?.invokeOnCompletion { if (it != null) runCatching { conn.disconnect() } }
        try {
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Authorization", "Token ${token.trim()}")
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val j = runCatching { JSONObject(text) }.getOrNull()
            if (code !in 200..299) throw ApiError(code, j?.optString("error").orEmpty().ifBlank { "HTTP $code" })
            j ?: JSONObject()
        } finally { onCancel?.dispose(); conn.disconnect() }
    }
}
