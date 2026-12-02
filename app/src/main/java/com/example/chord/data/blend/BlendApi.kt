package com.example.chord.data.blend

import com.example.chord.data.profile.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone

/** One song in your taste snapshot. [plays] = lifetime, [recent] = last 30 days. */
data class TasteSong(
    val id: String,
    val title: String,
    val artist: String,
    val thumb: String?,
    val weight: Double,
    val plays: Int = 0,
    val recent: Int = 0,
    val favourite: Boolean = false,
)

data class TasteArtist(val name: String, val weight: Double)

/** What this phone sends to the server. Small on purpose. */
data class Taste(val songs: List<TasteSong>, val artists: List<TasteArtist>)

data class BlendMember(
    val ref: String,
    val name: String,
    val avatar: String,
    val me: Boolean,
    val owner: Boolean,
    /** How many songs this person has shared. 0 = still waiting for their taste. */
    val songs: Int,
    val tasteAt: Long,
)

/** [by] = positions in [BlendView.members] of the people this song comes from. Never empty. */
data class BlendSong(val id: String, val title: String, val artist: String, val thumb: String?, val by: List<Int>)

/** Match between two members. [basis] names what was compared: artists, songs, recent, genres. */
data class BlendPair(val a: Int, val b: Int, val score: Int, val early: Boolean, val basis: List<String>)

data class SharedGenre(val name: String, val members: List<Int>)

data class GenreShare(val name: String, val percent: Int)

data class MemberGenres(val member: Int, val top: List<GenreShare>)

/** [status]: off (server has no genre source), unavailable, partial, ready. */
data class BlendGenres(
    val status: String = "off",
    val source: String = "",
    val shared: List<SharedGenre> = emptyList(),
    val members: List<MemberGenres> = emptyList(),
)

data class MemberDifference(val member: Int, val artist: String, val thumb: String?, val genre: String?)

data class MemberCount(val member: Int, val count: Int)

/** One story page. The server only sends a card when the data supports it. */
sealed interface StoryCard {
    data class Match(val score: Int, val change: Int?, val early: Boolean) : StoryCard
    data class Together(val song: BlendSong) : StoryCard
    data class Artist(val name: String, val thumb: String?, val members: List<Int>) : StoryCard
    /** [of] = how many members have genre data. */
    data class Genre(val name: String, val members: List<Int>, val of: Int) : StoryCard
    data class Differ(val items: List<MemberDifference>) : StoryCard
    data class Added(val total: Int, val items: List<MemberCount>) : StoryCard
}

data class BlendView(
    val id: String,
    val members: List<BlendMember>,
    /** 0..100, null until two people have shared enough music. */
    val score: Int?,
    /** Change against about a week ago. */
    val change: Int?,
    /** True while some libraries are still small. */
    val early: Boolean,
    /** none, some or all pairs had genre data in their match. */
    val genresInScore: String,
    val sharedArtists: List<String>,
    val pairs: List<BlendPair>,
    val genres: BlendGenres,
    val stories: List<StoryCard>,
    val songs: List<BlendSong>,
    val locked: Boolean,
    val maxMembers: Int,
    /** The server's answer as received, kept for the offline copy. */
    val raw: String,
)

class BlendException(val code: Int, message: String, val reason: String = "") : Exception(message) {
    /** The Blend no longer exists for this user. */
    val gone: Boolean get() = code == 404 && (reason == "gone" || message == "You are not in this Blend")

    /** Worth trying again later without the user doing anything. */
    val transient: Boolean get() = code == 0 || code == 409 || code == 429 || code >= 500
}

/**
 * Talks to the Blend server (blend-worker/). Plain HttpURLConnection, no extra libraries.
 *
 * BASE_URL: after you deploy the worker, put its address here.
 */
object BlendApi {
    const val BASE_URL = "https://chord-blend.chordmusic.workers.dev"

    fun inviteLink(id: String) = "$BASE_URL/j/$id"

    /** [nonce] makes a retry return the same Blend instead of making a second one. */
    suspend fun create(nonce: String): String {
        val offsetMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
        val body = profileJson().put("nonce", nonce).put("tz", offsetMinutes)
        return call("POST", "/blend", body).optString("id").ifBlank { throw unexpected() }
    }

    suspend fun join(id: String): BlendView = view(call("POST", "/blend/$id/join", profileJson()))

    suspend fun get(id: String): BlendView = view(call("GET", "/blend/$id", null))

    suspend fun putTaste(id: String, taste: Taste): BlendView {
        val body = profileJson().apply {
            put("songs", JSONArray().apply {
                taste.songs.forEach {
                    put(
                        JSONObject().put("id", it.id).put("t", it.title).put("a", it.artist)
                            .put("th", it.thumb.orEmpty()).put("w", it.weight)
                            .put("p", it.plays).put("r", it.recent).put("f", if (it.favourite) 1 else 0),
                    )
                }
            })
            put("artists", JSONArray().apply {
                taste.artists.forEach { put(JSONObject().put("n", it.name).put("w", it.weight)) }
            })
        }
        return view(call("PUT", "/blend/$id/taste", body))
    }

    suspend fun leave(id: String) {
        call("DELETE", "/blend/$id/me", null)
    }

    /** Owner only. */
    suspend fun removeMember(id: String, ref: String): BlendView =
        view(call("DELETE", "/blend/$id/members/$ref", null))

    /** Owner only. A locked Blend takes no new people. */
    suspend fun setLocked(id: String, locked: Boolean): BlendView =
        view(call("POST", "/blend/$id/lock", JSONObject().put("locked", locked)))

    // ---- reading -------------------------------------------------------------

    private fun view(j: JSONObject): BlendView =
        try {
            parse(j)
        } catch (e: JSONException) {
            throw unexpected()
        }

    /** Also reads the copy cached on the phone, including ones saved by older versions. */
    fun parse(j: JSONObject): BlendView {
        val members = j.getJSONArray("members").objects().map { m ->
            BlendMember(
                ref = m.optString("ref"),
                name = m.getString("name"),
                avatar = m.getString("avatar"),
                me = m.optBoolean("me"),
                owner = m.optBoolean("owner"),
                songs = m.optInt("songs"),
                tasteAt = m.optLong("tasteAt"),
            )
        }
        val genres = j.optJSONObject("genres")
        return BlendView(
            id = j.getString("id"),
            members = members,
            score = j.intOrNull("score"),
            change = j.intOrNull("change"),
            early = j.optBoolean("early"),
            genresInScore = j.optString("genresInScore", "none"),
            sharedArtists = j.optJSONArray("sharedArtists").strings(),
            pairs = j.optJSONArray("pairs").objects().map {
                BlendPair(it.getInt("a"), it.getInt("b"), it.getInt("score"), it.optBoolean("early"), it.optJSONArray("basis").strings())
            },
            genres = if (genres == null) BlendGenres() else BlendGenres(
                status = genres.optString("status", "off"),
                source = genres.optString("source"),
                shared = genres.optJSONArray("shared").objects().map {
                    SharedGenre(it.getString("name"), it.optJSONArray("members").ints())
                },
                members = genres.optJSONArray("members").objects().map { g ->
                    MemberGenres(
                        g.getInt("member"),
                        g.optJSONArray("top").objects().map { GenreShare(it.getString("name"), it.optInt("share")) },
                    )
                },
            ),
            stories = j.optJSONArray("stories").objects().mapNotNull(::story),
            // Distinct: a copy saved by an older version can repeat a song.
            songs = j.getJSONArray("songs").objects().map(::song).distinctBy { it.id },
            locked = j.optBoolean("locked"),
            maxMembers = j.optInt("max", 8),
            raw = j.toString(),
        )
    }

    private fun song(s: JSONObject) = BlendSong(
        id = s.getString("id"),
        title = s.optString("t"),
        artist = s.optString("a"),
        thumb = s.textOrNull("th"),
        by = s.optJSONArray("by").ints(),
    )

    /** Unknown card types are skipped, so a newer server does not break this app. */
    private fun story(s: JSONObject): StoryCard? = when (s.optString("type")) {
        "match" -> StoryCard.Match(s.getInt("score"), s.intOrNull("change"), s.optBoolean("early"))
        "song" -> s.optJSONObject("song")?.let { StoryCard.Together(song(it)) }
        "artist" -> StoryCard.Artist(s.getString("name"), s.textOrNull("th"), s.optJSONArray("members").ints())
        "genre" -> StoryCard.Genre(s.getString("name"), s.optJSONArray("members").ints(), s.optInt("of"))
        "differ" -> StoryCard.Differ(
            s.optJSONArray("items").objects().map {
                MemberDifference(it.getInt("member"), it.getString("artist"), it.textOrNull("th"), it.textOrNull("genre"))
            },
        )
        "added" -> StoryCard.Added(
            s.optInt("total"),
            s.optJSONArray("items").objects().map { MemberCount(it.getInt("member"), it.optInt("count")) },
        )
        else -> null
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { getJSONObject(it) }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else List(length()) { getString(it) }

    private fun JSONArray?.ints(): List<Int> =
        if (this == null) emptyList() else List(length()) { getInt(it) }

    private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else optInt(key)

    private fun JSONObject.textOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).ifBlank { null }

    // ---- network -------------------------------------------------------------

    private fun profileJson() = JSONObject()
        .put("name", ProfileStore.displayName())
        .put("avatar", ProfileStore.avatar)

    private fun offline() = BlendException(0, "No connection. Try again later")

    private fun unexpected() = BlendException(500, "Unexpected answer from the Blend server")

    private suspend fun call(method: String, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val c = (URL(BASE_URL + path).openConnection() as HttpURLConnection).also { conn = it }
                c.requestMethod = method
                c.connectTimeout = 12_000
                c.readTimeout = 20_000
                c.setRequestProperty("X-Uid", ProfileStore.uid)
                c.setRequestProperty("X-Key", ProfileStore.key)
                c.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val error = runCatching { JSONObject(text) }.getOrNull()
                    throw BlendException(
                        code,
                        friendly(code, error?.optString("error").orEmpty()),
                        error?.optString("reason").orEmpty(),
                    )
                }
                JSONObject(text)
            } catch (e: IOException) {
                throw offline()
            } catch (e: JSONException) {
                throw unexpected()
            } finally {
                conn?.disconnect()
            }
        }

    private fun friendly(code: Int, server: String): String = when {
        server.isNotBlank() -> server
        code == 429 || code == 1015 -> "Blend is busy right now. Try again later"
        code >= 500 -> "Blend server problem. Try again later"
        else -> "Something went wrong ($code)"
    }
}
