package com.example.chord.data.blend

import android.content.Context
import android.content.SharedPreferences
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.chord.data.library.LibraryStore
import com.example.chord.data.model.Song
import com.example.chord.data.profile.ProfileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One Blend you are in. [playlistId] = the playlist on this phone that mirrors it. */
data class BlendEntry(val id: String, val playlistId: Long)

data class BlendState(
    val entries: List<BlendEntry> = emptyList(),
    /** Last answer from the server per Blend id. Shown at once, even offline. */
    val views: Map<String, BlendView> = emptyMap(),
    val busy: Set<String> = emptySet(),
    /** Why the last update of a Blend failed. Cleared by the next good one. */
    val errors: Map<String, String> = emptyMap(),
    /** One-off news for the user, such as a Blend that ended. */
    val notice: String? = null,
)

/**
 * Your Blends on this phone.
 *
 * Each Blend is mirrored into a normal playlist (LibraryStore, source "blend:ID").
 * So it shows in Library, plays, and can be downloaded like any playlist, with no new player code.
 * A sync = send your fresh taste, get the merged list, swap that playlist's songs in one step.
 *
 * Every change (create, join, leave, sync) runs under one lock, so they never overlap:
 * a slow sync cannot bring back a Blend you just left.
 *
 * Saved in SharedPreferences "chord_blend" (part of the backup file).
 */
object BlendStore {
    const val SOURCE_PREFIX = "blend:"

    private const val FILE = "chord_blend"   // listed in BackupManager.PREFS. Rename there too.
    private const val K_ENTRIES = "entries"
    private const val K_CREATE_NONCE = "create_nonce"
    private const val VIEW_PREFIX = "view_"
    private const val WORK = "chord_blend_sync"
    private const val UPLOAD_EVERY_MS = 10 * 60 * 1000L

    private val _state = MutableStateFlow(BlendState())
    val state: StateFlow<BlendState> = _state.asStateFlow()

    private val lock = Mutex()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefs: SharedPreferences? = null
    private val syncedAt = ConcurrentHashMap<String, Long>()

    /** True after a restore, until the app restarts: memory is stale and must not be saved. */
    @Volatile private var frozen = false

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        val entries = runCatching {
            val arr = JSONArray(p.getString(K_ENTRIES, "[]"))
            List(arr.length()) { BlendEntry(arr.getJSONObject(it).getString("id"), arr.getJSONObject(it).optLong("pl", 0L)) }
        }.getOrDefault(emptyList()).distinctBy { it.id }
        val views = entries.mapNotNull { e ->
            runCatching { e.id to BlendApi.parse(JSONObject(p.getString(VIEW_PREFIX + e.id, "").orEmpty())) }.getOrNull()
        }.toMap()
        _state.value = BlendState(entries, views)
        schedule(context)
    }

    // ---- actions -------------------------------------------------------------

    /**
     * Makes a new Blend and returns its id (the invite code). Success means the Blend exists.
     * If the first sync fails, the reason is in [BlendState.errors] and it is retried later.
     */
    suspend fun create(ctx: Context): Result<String> = catching {
        val id = locked {
            val nonce = prefs?.getString(K_CREATE_NONCE, null) ?: UUID.randomUUID().toString().also {
                prefs?.edit()?.putString(K_CREATE_NONCE, it)?.apply()
            }
            BlendApi.create(nonce).also {
                addEntry(BlendEntry(it, 0L))
                prefs?.edit()?.remove(K_CREATE_NONCE)?.apply()
            }
        }
        syncOne(ctx, id)
        id
    }

    /** Join with a code, an invite link or the whole invite message. Safe to repeat. */
    suspend fun join(ctx: Context, input: String): Result<String> = catching {
        val id = parseCode(input) ?: throw BlendException(400, "That does not look like a Blend code")
        locked<Unit> {
            if (!has(id)) {
                val view = BlendApi.join(id)
                addEntry(BlendEntry(id, 0L))
                publish(view)
            }
        }
        syncOne(ctx, id)
        id
    }

    suspend fun leave(ctx: Context, id: String): Result<Unit> = catching {
        // Once started, leaving finishes even if the screen is closed.
        locked { withContext(NonCancellable) {
            // Tell the server first. If you are already gone there, still clean up here.
            try {
                BlendApi.leave(id)
            } catch (e: BlendException) {
                if (!e.gone) throw e
            }
            val lib = LibraryStore.get(ctx)
            ownPlaylist(lib, id)?.let { lib.delete(it) }
            removeLocal(id)
        } }
    }

    /** Owner only. */
    suspend fun removeMember(ctx: Context, id: String, ref: String): Result<Unit> = catching {
        locked { guarded(ctx, id) { adopt(ctx, BlendApi.removeMember(id, ref)) } }
    }

    /** Owner only. */
    suspend fun setLocked(ctx: Context, id: String, closed: Boolean): Result<Unit> = catching {
        locked { guarded(ctx, id) { adopt(ctx, BlendApi.setLocked(id, closed)) } }
    }

    /** Send fresh taste, get the merge, update the mirror playlist. */
    suspend fun syncOne(ctx: Context, id: String): Result<BlendView> =
        pull(ctx, id) { BlendApi.putTaste(id, withContext(Dispatchers.IO) { TasteBuilder.build(ctx) }) }
            .onSuccess { syncedAt[id] = System.currentTimeMillis() }

    /** Just fetch, no upload. Cheap. */
    suspend fun refresh(ctx: Context, id: String): Result<BlendView> =
        pull(ctx, id) { BlendApi.get(id) }

    /**
     * The Blend tab was opened. Friends' changes are fetched every time; your own taste
     * is uploaded at most every ten minutes.
     */
    suspend fun openTab(ctx: Context) {
        if (!ProfileStore.isSet) return
        for (e in _state.value.entries) {
            val recent = System.currentTimeMillis() - (syncedAt[e.id] ?: 0L) < UPLOAD_EVERY_MS
            if (recent) refresh(ctx, e.id) else syncOne(ctx, e.id)
        }
    }

    /**
     * Syncs every Blend. Used by the daily worker and after a profile change.
     * Returns true when something failed that is worth trying again later.
     */
    suspend fun syncAll(ctx: Context): Boolean {
        if (!ProfileStore.isSet) return false
        var retry = false
        for (e in _state.value.entries) {
            val error = syncOne(ctx, e.id).exceptionOrNull() as? BlendException
            if (error?.transient == true) retry = true
        }
        return retry
    }

    /** Fire and forget: keeps running even if the screen that asked is closed (profile save). */
    fun syncAllInBackground(ctx: Context) {
        val app = ctx.applicationContext
        appScope.launch { catching { syncAll(app) } }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    /**
     * Runs a backup restore with no Blend work in progress. After a successful restore
     * nothing more is written until the app restarts, so old data cannot overwrite new.
     */
    suspend fun <T> duringRestore(block: suspend () -> T): T = lock.withLock {
        frozen = true
        var done = false
        try {
            block().also { done = true }
        } finally {
            if (!done) frozen = false
        }
    }

    // ---- internals -----------------------------------------------------------

    private suspend fun <T> locked(block: suspend () -> T): T = lock.withLock {
        if (frozen) throw BlendException(400, "Restart Chord to finish restoring")
        block()
    }

    private suspend fun pull(ctx: Context, id: String, fetch: suspend () -> BlendView): Result<BlendView> = catching {
        locked {
            // Checked inside the lock: you may have left while this call was waiting.
            if (!has(id)) throw BlendException(400, "You are no longer in this Blend")
            _state.update { it.copy(busy = it.busy + id) }
            try {
                guarded(ctx, id) { fetch().also { adopt(ctx, it) } }
            } finally {
                _state.update { it.copy(busy = it.busy - id) }
            }
        }
    }

    /** Records failures, and drops a Blend the server says is gone. Call under the lock. */
    private suspend fun <T> guarded(ctx: Context, id: String, block: suspend () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is BlendException && e.gone) {
                // Keep the songs: the playlist just stops being a Blend.
                val lib = LibraryStore.get(ctx)
                ownPlaylist(lib, id)?.let { lib.setSource(it, null) }
                removeLocal(id)
                _state.update { it.copy(notice = "A Blend ended. Its songs are still in your Library") }
            } else {
                val message = (e as? BlendException)?.message ?: "Could not update this Blend"
                _state.update { it.copy(errors = it.errors + (id to message)) }
            }
            throw e
        }

    private fun has(id: String) = _state.value.entries.any { it.id == id }

    private fun addEntry(e: BlendEntry) {
        _state.update { s -> if (s.entries.any { it.id == e.id }) s else s.copy(entries = s.entries + e) }
        persistEntries()
    }

    private fun removeLocal(id: String) {
        _state.update { s ->
            s.copy(
                entries = s.entries.filterNot { it.id == id },
                views = s.views - id,
                errors = s.errors - id,
            )
        }
        persistEntries()
        prefs?.edit()?.remove(VIEW_PREFIX + id)?.apply()
    }

    private fun persistEntries() {
        val arr = JSONArray()
        _state.value.entries.forEach { arr.put(JSONObject().put("id", it.id).put("pl", it.playlistId)) }
        prefs?.edit()?.putString(K_ENTRIES, arr.toString())?.apply()
    }

    private fun publish(view: BlendView) {
        prefs?.edit()?.putString(VIEW_PREFIX + view.id, view.raw)?.apply()
        _state.update { it.copy(views = it.views + (view.id to view), errors = it.errors - view.id) }
    }

    private suspend fun adopt(ctx: Context, view: BlendView) {
        writePlaylist(ctx, view)
        publish(view)
    }

    /**
     * The playlist that really mirrors this Blend. The saved number alone is not trusted:
     * after a restore it can point at one of your own playlists.
     */
    private suspend fun ownPlaylist(lib: LibraryStore, id: String): Long? {
        val source = SOURCE_PREFIX + id
        val saved = _state.value.entries.firstOrNull { it.id == id }?.playlistId ?: 0L
        return if (saved > LibraryStore.FAVOURITES_ID && lib.sourceOf(saved) == source) saved
        else lib.idBySource(source)
    }

    private suspend fun writePlaylist(ctx: Context, view: BlendView) {
        val lib = LibraryStore.get(ctx)
        val id = view.id
        val name = playlistName(view)
        val existing = ownPlaylist(lib, id)
        val pid = existing ?: lib.create(name, source = SOURCE_PREFIX + id)
        if (existing != null) lib.rename(pid, name)
        _state.update { s -> s.copy(entries = s.entries.map { if (it.id == id) it.copy(playlistId = pid) else it }) }
        persistEntries()

        // An empty answer (nobody has shared taste yet) must not wipe a good playlist.
        if (view.songs.isEmpty()) return
        lib.replaceAll(pid, view.songs.map { Song(title = it.title, details = it.artist, videoId = it.id, thumbnailUrl = it.thumb) })
    }

    private fun playlistName(v: BlendView): String {
        val names = v.members.map { it.name }
        return when {
            names.size <= 1 -> "Blend"
            names.size == 2 -> "Blend · ${names[0]} + ${names[1]}"
            else -> "Blend · ${names[0]}, ${names[1]} +${names.size - 2}"
        }
    }

    /** runCatching, but a cancelled coroutine stays cancelled. */
    private inline fun <T> catching(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private val LINK = Regex("(?:/j/|blend/join/)([A-Za-z2-9]{8})(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
    private val CODE = Regex("[A-Z2-9]{8}")
    private val CODE_IN_TEXT = Regex("(?<![A-Za-z0-9])[A-Z2-9]{8}(?![A-Za-z0-9])")

    /** Accepts "ABCD2345", "abcd-2345", an invite link, or a message that contains one. */
    fun parseCode(input: String): String? {
        val text = input.trim()
        LINK.find(text)?.let { return it.groupValues[1].uppercase() }
        if (text.length <= 11) {
            val typed = text.filter { it.isLetterOrDigit() }.uppercase()
            if (CODE.matches(typed)) return typed
        }
        return CODE_IN_TEXT.findAll(text).map { it.value }.distinct().singleOrNull()
    }

    // ---- daily refresh -------------------------------------------------------

    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<BlendWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

/** Once a day: send fresh taste, pull the evolved Blend. */
class BlendWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        ProfileStore.init(applicationContext)
        BlendStore.init(applicationContext)
        val retry = BlendStore.syncAll(applicationContext)
        return if (retry && runAttemptCount < 3) Result.retry() else Result.success()
    }
}
