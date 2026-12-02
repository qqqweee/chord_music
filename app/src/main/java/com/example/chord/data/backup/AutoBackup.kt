package com.example.chord.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.chord.data.library.LibraryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Daily backup into a folder the user picked (Documents, a Drive-synced folder, an SD card ...).
 * That folder lives OUTSIDE the app, so it survives uninstall. Install again, tap Restore, pick the file.
 *
 * Safety rules:
 *  - The backup is built in cache and checked first. A bad file never replaces a good one.
 *  - Nothing is written when the app has no data yet (fresh install), so an empty app can not
 *    overwrite a good backup.
 *  - If we have no saved link to the file, a NEW file is made. An old backup is never overwritten blindly.
 */
object AutoBackup {
    private const val PREFS = "chord_backup"   // NOT part of the backup itself
    private const val K_TREE = "tree"
    private const val K_FILE = "file"
    private const val K_LAST = "last_at"
    private const val K_ERROR = "last_error"
    private const val WORK = "chord_auto_backup"
    private const val FILE_NAME = "chord-backup." + BackupManager.EXT

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun tree(ctx: Context): Uri? = prefs(ctx).getString(K_TREE, null)?.let(Uri::parse)
    fun lastAt(ctx: Context): Long = prefs(ctx).getLong(K_LAST, 0L)
    fun lastError(ctx: Context): String? = prefs(ctx).getString(K_ERROR, null)

    /** [uri] null = turn off. The caller already took the persistable permission. */
    fun setTree(ctx: Context, uri: Uri?) {
        prefs(ctx).edit().apply {
            if (uri == null) remove(K_TREE) else putString(K_TREE, uri.toString())
            remove(K_FILE); remove(K_ERROR)
        }.apply()
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watcher: Job? = null

    /**
     * Save right after a change, not only once a day. Any playlist or favourite change (song added or
     * removed, playlist made or renamed, like toggled) starts a short timer. When changes stop for
     * [QUIET_MS], one backup runs. Ten quick taps = one backup. Does nothing until a folder is picked.
     * Call once at app start.
     */
    @OptIn(FlowPreview::class)
    fun watch(ctx: Context) {
        if (watcher?.isActive == true) return
        val app = ctx.applicationContext
        watcher = scope.launch {
            LibraryStore.get(app).changeCount
                .drop(1)                  // the value at start is not a change
                .debounce(QUIET_MS)
                .collect { if (tree(app) != null) run(app) }
        }
    }

    private const val QUIET_MS = 10_000L

    /** Returns null when fine (or nothing to do), otherwise a short reason. */
    suspend fun run(ctx: Context): String? = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val tree = tree(app) ?: return@withContext null
        if (BackupManager.isEmpty(app)) return@withContext null

        val tmp = File(app.cacheDir, "auto-backup.tmp")
        try {
            // 1. Build + verify in cache.
            tmp.outputStream().use { BackupManager.write(app, it) }
            check(verify(app, tmp)) { "Backup check failed" }

            // 2. Copy into the folder.
            val resolver = app.contentResolver
            val saved = prefs(app).getString(K_FILE, null)?.let(Uri::parse)
            var target = saved
            fun copyTo(uri: Uri) {
                (resolver.openOutputStream(uri, "wt") ?: error("Cannot write to the folder")).use { out ->
                    tmp.inputStream().use { it.copyTo(out) }
                }
            }
            val ok = saved != null && runCatching { copyTo(saved) }.isSuccess
            if (!ok) {
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                target = DocumentsContract.createDocument(resolver, parent, BackupManager.MIME, FILE_NAME)
                    ?: error("Cannot create a file in the folder")
                copyTo(target)
            }
            prefs(app).edit().putString(K_FILE, target.toString()).putLong(K_LAST, System.currentTimeMillis())
                .remove(K_ERROR).apply()
            null
        } catch (e: Exception) {
            val msg = e.message ?: "Backup failed"
            prefs(app).edit().putString(K_ERROR, msg).apply()
            msg
        } finally {
            tmp.delete()
        }
    }

    /** Dry-run restore: true if the file parses end to end. Writes nothing. */
    private fun verify(app: Context, file: File): Boolean = try {
        BackupManager.check(app) { file.inputStream() }
        true
    } catch (e: Exception) {
        false
    }
}

class AutoBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        AutoBackup.run(applicationContext)   // errors are stored for Settings to show. No retry storm.
        return Result.success()
    }
}