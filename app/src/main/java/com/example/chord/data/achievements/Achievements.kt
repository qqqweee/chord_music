package com.example.chord.data.achievements

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.chord.data.blend.BlendStore
import com.example.chord.data.history.HistoryStore
import com.example.chord.data.library.LibraryStore
import com.example.chord.data.local.LocalMusicRepository
import com.example.chord.data.profile.AdminKeys
import com.example.chord.data.profile.ProfileStore
import com.example.chord.data.stats.ListenStatsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A message for the "unlocked" banner. [id] is null for the one-time summary. */
data class AchievementNews(val id: String?, val title: String, val text: String)

/**
 * Your achievements on this phone. Reads the stores you already have, writes only its own file.
 * Once unlocked, an achievement stays unlocked.
 *
 * Saved in SharedPreferences "chord_achievements" (part of the backup file).
 */
object Achievements {
    private const val FILE = "chord_achievements"   // listed in BackupManager.PREFS. Rename there too.
    private const val UNLOCK = "u_"                  // u_<id> = time it was unlocked
    private const val K_SHARED = "shared_song"
    private const val K_SEEDED = "seeded"

    private var prefs: SharedPreferences? = null
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** id to unlock time. */
    var unlocked by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** id to progress, for the bars. */
    var progress by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** Banners waiting to be shown, oldest first. */
    var news by mutableStateOf<List<AchievementNews>>(emptyList())
        private set

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        unlocked = p.all.entries
            .filter { it.key.startsWith(UNLOCK) }
            .associate { it.key.removePrefix(UNLOCK) to (it.value as? Long ?: 0L) }
    }

    fun newsShown() {
        news = news.drop(1)
    }

    /** Checks the rules against your data and unlocks what is earned. Safe to call often. */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        init(app)
        lock.withLock {
            val facts = try {
                withContext(Dispatchers.IO) { readFacts(app) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return   // a busy or restoring database: try again next time
            }
            val first = prefs?.getBoolean(K_SEEDED, false) != true
            val fresh = AchievementRules.newlyEarned(facts, unlocked.keys)
            withContext(Dispatchers.Main) {
                save(fresh)
                progress = AchievementRules.all.associate { it.id to AchievementRules.progress(it, facts, unlocked.keys) }
                // First run on an old install can unlock many at once: one summary, not a pile of banners.
                news = news + when {
                    fresh.isEmpty() -> emptyList()
                    first && fresh.size > 2 -> listOf(AchievementNews(null, "Achievements are here", "You already earned ${fresh.size}"))
                    else -> fresh.mapNotNull { id -> AchievementRules.byId[id]?.let { AchievementNews(id, it.title, "Achievement unlocked") } }
                }
                if (first) prefs?.edit()?.putBoolean(K_SEEDED, true)?.apply()
            }
        }
    }

    /** Call when the user shares a song. */
    fun noteShare(context: Context) {
        val app = context.applicationContext
        init(app)
        prefs?.edit()?.putBoolean(K_SHARED, true)?.apply()
        scope.launch { refresh(app) }
    }

    /** Owner only: code that gives one owner achievement to one friend. Null if not allowed. */
    fun giftCode(friendId: String, id: String): String? {
        if (!ProfileStore.isOwner) return null
        if (AdminKeys.clean(friendId).length != 8) return null
        if (AchievementRules.byId[id]?.kind != AchievementKind.Owner) return null
        return AdminKeys.badge(friendId, id)
    }

    /** Opens an owner achievement with a code. Null when the code is not one for this phone. */
    fun redeem(context: Context, code: String): Achievement? {
        init(context)
        val got = AchievementRules.all.firstOrNull {
            it.kind == AchievementKind.Owner && AdminKeys.checkBadge(code, ProfileStore.friendId, it.id)
        } ?: return null
        if (got.id !in unlocked) {
            save(listOf(got.id))
            news = news + AchievementNews(got.id, got.title, "Achievement unlocked")
        }
        return got
    }

    private fun save(ids: List<String>) {
        val add = ids.filter { it !in unlocked }
        if (add.isEmpty()) return
        val now = System.currentTimeMillis()
        val edit = prefs?.edit()
        add.forEach { edit?.putLong(UNLOCK + it, now) }
        edit?.apply()
        unlocked = unlocked + add.associateWith { now }
    }

    // ---- reading your data ---------------------------------------------------

    private fun readFacts(app: Context): Facts {
        val history = HistoryStore.get(app).readableDatabase
        val stats = ListenStatsStore.get(app).readableDatabase
        val library = LibraryStore.get(app).readableDatabase
        val local = LocalMusicRepository.PREFIX + "%"

        val dayMs = HashMap<String, Long>()
        stats.rawQuery("SELECT day, SUM(ms) FROM listen GROUP BY day", null).use {
            while (it.moveToNext()) dayMs[it.getString(0)] = it.getLong(1)
        }
        val hourMs = HashMap<Int, Long>()
        stats.rawQuery("SELECT hour, SUM(ms) FROM hourly GROUP BY hour", null).use {
            while (it.moveToNext()) hourMs[it.getInt(0)] = it.getLong(1)
        }

        BlendStore.init(app)
        val blend = BlendStore.state.value
        val views = blend.entries.mapNotNull { blend.views[it.id] }.filter { v -> v.members.any { it.me } }
        val bestMatch = views.flatMap { v ->
            val mine = v.pairs
                .filter { !it.early && (v.members.getOrNull(it.a)?.me == true || v.members.getOrNull(it.b)?.me == true) }
                .map { it.score }
            // With two people the Blend score is your match with that friend.
            mine + listOfNotNull(v.score.takeIf { v.members.size == 2 && !v.early })
        }.maxOrNull() ?: 0

        return Facts(
            plays = history.number("SELECT COALESCE(SUM(playCount),0) FROM play_history"),
            dayMs = dayMs,
            hourMs = hourMs,
            artists = history.number("SELECT COUNT(DISTINCT artist) FROM play_history WHERE playCount>0 AND artist<>''"),
            topArtistPlays = history.number(
                "SELECT COALESCE(MAX(c),0) FROM (SELECT SUM(playCount) c FROM play_history WHERE artist<>'' GROUP BY artist)"
            ),
            topSongPlays = history.number("SELECT COALESCE(MAX(playCount),0) FROM play_history"),
            // The long scan is only needed until Old Friend is unlocked.
            longestReplayGapDays = if ("old_friend" in unlocked) 0L else replayGapDays(history),
            favourites = library.number("SELECT COUNT(*) FROM playlist_songs WHERE playlistId=${LibraryStore.FAVOURITES_ID}"),
            ownPlaylists = library.number("SELECT COUNT(*) FROM playlists WHERE kind=0 AND source IS NULL"),
            importedPlaylists = library.number("SELECT COUNT(*) FROM playlists WHERE source LIKE 'yt:%' OR source LIKE 'sp:%'"),
            localSongsPlayed = history.number("SELECT COUNT(*) FROM play_history WHERE playCount>0 AND videoId LIKE '$local'"),
            sharedSong = prefs?.getBoolean(K_SHARED, false) == true,
            blendMembers = (views.maxOfOrNull { it.members.size } ?: 0).toLong(),
            bestMatch = bestMatch.toLong(),
        )
    }

    private fun replayGapDays(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT videoId, ts FROM play_log ORDER BY videoId, ts", null).use {
            var song: String? = null
            var last = 0L
            var best = 0L
            while (it.moveToNext()) {
                val id = it.getString(0)
                val ts = it.getLong(1)
                if (id == song) best = maxOf(best, ts - last)
                song = id
                last = ts
            }
            best / 86_400_000L
        }

    private fun SQLiteDatabase.number(sql: String): Long =
        rawQuery(sql, null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
}
