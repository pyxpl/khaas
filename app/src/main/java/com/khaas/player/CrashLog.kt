package com.khaas.player

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.launch
import java.io.PrintWriter
import java.io.StringWriter

/** Saves the reason of any crash (app or playback service) so the next start can show it. Nothing is ever sent anywhere. */
class KhaasApplication : Application(), androidx.work.Configuration.Provider {
    /** WorkManager is created on first use (see the manifest), so it no longer costs anything while the app starts. */
    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().setMinimumLoggingLevel(android.util.Log.ERROR).build()

    override fun onCreate() {
        super.onCreate()
        // Offline mode: follow the saved setting for the whole life of the app (every network call goes through AppHttp).
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).launch {
            runCatching { com.khaas.player.settings.ExtraStore.flow(this@KhaasApplication).collect { com.khaas.player.data.AppHttp.offline = it.offlineMode } }
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            // A failed background job (a lyrics download, a cover lookup) must not close the music app: it is noted in its own file and the
            // app carries on. Real errors (out of memory...), the main thread and everything else stop and show the crash note as before.
            val background = (t.name.startsWith("DefaultDispatcher-worker") || t.name.startsWith("OkHttp ")) && e !is Error
            runCatching {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                File(filesDir, if (background) "background-last.txt" else "crash-last.txt").writeText(
                    "Khaas ${if (background) "background error" else "crash"} · thread ${t.name} · ${java.util.Date()}\n" +
                    "Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}\n\n" + sw.toString()
                )
            }
            if (!background) previous?.uncaughtException(t, e)
        }
    }
}

object CrashLog {
    fun last(ctx: Context): String? = File(ctx.filesDir, "crash-last.txt").takeIf { it.isFile }?.readText()?.take(6000)
    fun clear(ctx: Context) { File(ctx.filesDir, "crash-last.txt").delete() }
}

/** After a crash: shows what went wrong, with a Copy button, so it can be fixed instead of guessed at. */
@Composable fun CrashReportDialog() {
    val ctx = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.last(ctx)) }
    val r = report ?: return
    AlertDialog(
        onDismissRequest = { CrashLog.clear(ctx); report = null },
        title = { Text("Khaas closed unexpectedly") },
        text = {
            Text(r, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp,
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton({
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Khaas crash", r))
            }) { Text("Copy") }
        },
        dismissButton = { TextButton({ CrashLog.clear(ctx); report = null }) { Text("Close") } }
    )
}
