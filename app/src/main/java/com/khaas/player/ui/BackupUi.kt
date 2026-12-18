package com.khaas.player.ui

import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.khaas.player.data.Backup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Two one-time questions on a fresh install, and nothing at all afterwards:
 *  1) "Keep your data safe?"  -> opens the "All files access" screen, so Khaas can save into the Khaas folder.
 *  2) "Restore your old data?" -> only when a backup from an earlier install is found and this install is still empty.
 * [ready] = the welcome screen is gone.
 */
@Composable fun BackupPrompts(vm: PlayerVM, ready: Boolean) {
    if (!ready) return
    val ctx = LocalContext.current
    val extra by rememberExtra()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }          // bumps when we come back from the system screen / answer a question
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val access = remember(tick) { Backup.hasAccess() }
    val songs by produceState(0, vm.scanning, tick) { value = withContext(Dispatchers.IO) { vm.db.tracks().songCount() } }
    if (songs == 0) return                                   // nothing scanned yet: nothing to restore onto, and no reason to ask yet

    val fresh by produceState(false, songs, tick) {
        value = withContext(Dispatchers.IO) { vm.db.stats().usedCount() == 0 && vm.db.playlists().allPlaylists().isEmpty() }
    }
    val info by produceState<Backup.Info?>(null, access, tick) { value = if (access) Backup.peek() else null }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var askPerms by remember { mutableStateOf(false) }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.autoScan(); tick++ }

    result?.let { msg ->
        AlertDialog(onDismissRequest = { result = null; askPerms = true }, title = { Text("Restore") }, text = { Text(msg) },
            confirmButton = { TextButton({ result = null; askPerms = true }) { Text("OK") } })
        return
    }
    // A restore brings the settings back, but Android keeps permissions per install: ask for the ones those settings need again.
    if (askPerms) {
        val needOverlay = extra.islandMode != "OFF" && !android.provider.Settings.canDrawOverlays(ctx)
        val needNotif = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        val needAudio = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_MEDIA_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!needOverlay && !needNotif && !needAudio) { askPerms = false } else {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Allow permissions again") },
                text = {
                    Text("Your settings are back, but Android asks for permissions again after a reinstall:\n" +
                        (if (needAudio) "\n• Music and audio (to see your songs)" else "") +
                        (if (needNotif) "\n• Notifications (player controls)" else "") +
                        (if (needOverlay) "\n• Display over other apps (the dynamic island, which is switched on in your settings)" else ""))
                },
                confirmButton = {
                    TextButton({
                        val rt = buildList {
                            if (needAudio) add(android.Manifest.permission.READ_MEDIA_AUDIO)
                            if (needNotif) add(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (rt.isNotEmpty()) permLauncher.launch(rt.toTypedArray())
                        if (needOverlay) ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        askPerms = false
                    }) { Text("Allow") }
                },
                dismissButton = { TextButton({ askPerms = false }) { Text("Later") } }
            )
            return
        }
    }
    val i = info
    when {
        !Backup.restoreHandled(ctx) && access && i != null && fresh -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Bring your data back?") },
            text = {
                Text("Khaas found a backup from ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(i.savedAt))}: " +
                    "${i.favourites} favourites, ${i.playlists} playlists and your listening history and settings. Your music is not touched.")
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch { result = Backup.restore(ctx); busy = false; tick++ }
                }) { Text(if (busy) "Restoring…" else "Restore") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { Backup.setRestoreHandled(ctx); tick++ }) { Text("Start fresh") } }
        )
        !Backup.askedAccess(ctx) && !access && extra.autoBackup -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Keep your data safe?") },
            text = {
                Text("Khaas can save your favourites, playlists, listening stats and settings in a Khaas folder on your phone. " +
                    "Then they are still there after you uninstall and install a new version. It needs \"All files access\" once. Nothing is uploaded. " +
                    "Backups are currently unencrypted and stored in shared storage; other apps with broad file access may be able to read them. Keep the folder private.")
            },
            confirmButton = { TextButton({ Backup.setAskedAccess(ctx); ctx.startActivity(Backup.accessIntent(ctx)); tick++ }) { Text("Allow") } },
            dismissButton = { TextButton({ Backup.setAskedAccess(ctx); Backup.setRestoreHandled(ctx); tick++ }) { Text("Not now") } }
        )
    }
}
