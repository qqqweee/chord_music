package com.example.chord.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.chord.data.backup.AutoBackup
import com.example.chord.data.backup.BackupManager
import com.example.chord.data.blend.BlendStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings > Backup. Three jobs:
 *  - Save a backup file now (you choose where).
 *  - Restore from a backup file (after a reinstall).
 *  - Auto backup: pick a folder once, Chord saves there every day. The folder outlives uninstall.
 */
@Composable
fun BackupSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tree by remember { mutableStateOf(AutoBackup.tree(context)) }
    var lastAt by remember { mutableStateOf(AutoBackup.lastAt(context)) }
    var lastError by remember { mutableStateOf(AutoBackup.lastError(context)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    var restoredRows by remember { mutableStateOf<Int?>(null) }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupManager.MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            status = runCatching {
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot write there")
                    BackupManager.write(context, out)
                }
            }.fold({ "Saved. $it items in the backup" }, { "Backup failed: ${it.message}" })
            busy = false
        }
    }

    val pickRestore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Check the file first, so the warning only shows for a good backup.
        scope.launch {
            busy = true
            val check = runCatching {
                withContext(Dispatchers.IO) { BackupManager.check(context) { context.contentResolver.openInputStream(uri) } }
            }
            busy = false
            check.onSuccess { pendingRestore = uri; status = "" }
                .onFailure { status = it.message ?: "Could not read the file" }
        }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        AutoBackup.setTree(context, uri)
        AutoBackup.schedule(context)
        tree = uri
        scope.launch {
            busy = true
            val err = AutoBackup.run(context)
            lastAt = AutoBackup.lastAt(context); lastError = AutoBackup.lastError(context)
            status = err ?: "Auto backup is on"
            busy = false
        }
    }

    val folderName = remember(tree) {
        tree?.let { Uri.parse(it.toString()).lastPathSegment?.substringAfter(':')?.ifBlank { null } ?: "Selected folder" }
    }

    SettingsSection("Backup") {
        InfoRow(
            "Keeps your data safe",
            "Playlists, favourites, history, stats, profile, Blends and settings. Not YouTube sign-in or downloaded audio",
        )
        ActionRow(
            "Auto backup folder",
            when {
                folderName == null -> "Pick a folder outside the app. It survives uninstall"
                lastError != null -> "$folderName · Last try failed: $lastError"
                lastAt > 0 -> "$folderName · Saved ${ago(lastAt)}"
                else -> "$folderName · Waiting for first backup"
            },
            if (folderName == null) "Choose" else "Change",
        ) { pickFolder.launch(null) }
        if (folderName != null) {
            ActionRow("Back up now", "Save to the folder right away", if (busy) "Working…" else "Save") {
                if (busy) return@ActionRow
                scope.launch {
                    busy = true
                    val err = AutoBackup.run(context)
                    lastAt = AutoBackup.lastAt(context); lastError = AutoBackup.lastError(context)
                    status = err ?: "Backup saved"
                    busy = false
                }
            }
            ActionRow("Stop auto backup", "Files already saved stay in the folder", "Stop") {
                AutoBackup.setTree(context, null)
                tree = null; lastError = null
            }
        }
        ActionRow("Save a backup file", "Choose where to put one file. Drive, Downloads, anywhere", "Save as") {
            if (!busy) saveFile.launch(BackupManager.fileName())
        }
        ActionRow("Restore from a file", "After reinstalling. Replaces what is on this phone now", "Restore") {
            if (!busy) pickRestore.launch(arrayOf("*/*"))
        }
        if (status.isNotBlank()) InfoRow("Status", status)
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRestore = null },
            title = { Text("Restore this backup?") },
            text = { Text("Playlists, favourites, history, stats and settings on this phone will be replaced by the ones in the file. Chord restarts after.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true
                        val result = runCatching {
                            // No Blend sync may run during or after the restore, and leaving
                            // the screen must not cut it off half way.
                            BlendStore.duringRestore {
                                withContext(NonCancellable + Dispatchers.IO) {
                                    BackupManager.restore(context) { context.contentResolver.openInputStream(uri) }
                                }
                            }
                        }
                        busy = false
                        pendingRestore = null
                        result.onSuccess { restoredRows = it.rows }
                            .onFailure { status = it.message ?: "Restore failed" }
                    }
                }) { Text(if (busy) "Restoring…" else "Restore") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }

    restoredRows?.let { rows ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Restored") },
            text = { Text("$rows items brought back. Chord will restart now to load them.") },
            confirmButton = { TextButton(onClick = { BackupManager.restartApp(context) }) { Text("Restart") } },
        )
    }
}

private fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 1440 -> "${m / 60} h ago"
        else -> "${m / 1440} d ago"
    }
}
