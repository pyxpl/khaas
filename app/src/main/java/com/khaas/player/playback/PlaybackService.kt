package com.khaas.player.playback

import android.app.Service
import androidx.media3.session.DefaultMediaNotificationProvider
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.khaas.player.R
import com.khaas.player.data.Db
import com.khaas.player.data.QueueStore
import com.khaas.player.data.QueueWindow
import com.khaas.player.data.audioUri
import com.khaas.player.data.itemsFor
import com.khaas.player.settings.Prefs
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.khaas.player.settings.SettingsStore
import com.khaas.player.ui.AppState
import com.khaas.player.ui.IslandHost
import com.khaas.player.ui.MainActivity
import com.khaas.player.widget.PlayerWidget
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import java.util.Locale

/** Sits in front of the real audio sink and reports the actual output format without copying or analysing PCM. */
private fun pcmOf(e: Int): PcmEnc? = when (e) {
    C.ENCODING_PCM_16BIT -> PcmEnc.PCM16; C.ENCODING_PCM_24BIT -> PcmEnc.PCM24
    C.ENCODING_PCM_32BIT -> PcmEnc.PCM32; C.ENCODING_PCM_FLOAT -> PcmEnc.FLOAT; else -> null
}

@OptIn(UnstableApi::class)
private class OutputInfoSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var enc = C.ENCODING_PCM_16BIT
    private var ch = 2
    private var sr = 44100

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        if (inputFormat.pcmEncoding != Format.NO_VALUE) enc = inputFormat.pcmEncoding
        ch = inputFormat.channelCount
        sr = inputFormat.sampleRate
        val pe = pcmOf(enc)
        PlaybackService.sinkInfo = (pe?.label ?: "?") + " · " + AudioPathInfo.khz(sr)
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    companion object {
        private val finalWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val eq = EqProcessor()
        @Volatile var sinkInfo = ""
        @Volatile var engineText = ""
        @Volatile var lastError: String? = null
        /** Sleep timer state, read by the UI: elapsedRealtime when the timer fires (0 = none) / stop after the current song. */
        @Volatile var sleepAtMs = 0L
        @Volatile var sleepEndOfTrack = false
        private val AA = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    }
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private var thumbBitmapLoader: ThumbBitmapLoader? = null
    private var customNotificationProvider: KhaasNotificationProvider? = null
    private var island: IslandHost? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var sleep: SleepDetector? = null
    private var shake: ShakeDetector? = null
    private var shakeWanted = false
    private var sleepWanted = false
    private var sleepMin = 20
    private var builtBitPerfect: Boolean? = null
    private var dspBlocked = false
    private var lastPrefBp: Boolean? = null
    private var lastAudioKey: List<Any?>? = null            // unrelated toggles (looks, lyrics...) must not touch the player
    private var keepPlayingUntil = 0L
    private var prefs = Prefs()                         // latest saved preferences
    private val db by lazy { Db.get(this) }
    private var curFav = false
    private var favJob: Job? = null
    private var countJob: Job? = null
    private var timerJob: Job? = null
    private var exiting = false
    private var extraPrefs = com.khaas.player.settings.ExtraPrefs()     // lock-screen options live here
    private var lockRx: android.content.BroadcastReceiver? = null

    // ----- fade in / fade out -----
    @Volatile private var fadeMs = 0L
    private val mixer = GainMixer()
    private var sleepJob: Job? = null
    private var rampJob: Job? = null
    private var widgetJob: Job? = null
    private var widgetProgressJob: Job? = null
    private var widgetArtId: Long? = null
    private var widgetArt: android.graphics.Bitmap? = null   // play/pause toggles re-use the cover instead of decoding it again

    /** The ONLY place that writes player.volume: edge fade x play/pause ramp x sleep fade. */
    private fun applyVolume() {
        val d = player.duration; val pos = player.currentPosition
        val edge = if (fadeMs > 0 && d > 0)
            GainMixer.edge(pos, d, fadeMs, fadeIn = true, fadeOut = true) else 1f
        player.volume = mixer.total(edge)
    }

    private suspend fun ramp(from: Float, to: Float) {
        val steps = 12
        val ms = minOf(fadeMs, 600L)
        for (i in 1..steps) { mixer.ramp = from + (to - from) * i / steps; applyVolume(); delay(ms / steps) }
    }

    /** Wraps the player so play/pause (app, notification, headset, widget) fade smoothly. */
    private inner class FadingPlayer(p: Player) : ForwardingPlayer(p) {
        override fun play() {
            if (fadeMs > 0 && !wrappedPlayer.isPlaying) {
                rampJob?.cancel(); cancelSleepFade(); mixer.ramp = 0f; applyVolume()
                super.play()
                rampJob = scope.launch { ramp(0f, 1f) }
            } else super.play()
        }
        override fun pause() {
            if (fadeMs > 0 && wrappedPlayer.isPlaying) {
                rampJob?.cancel()
                rampJob = scope.launch { ramp(mixer.ramp, 0f); super@FadingPlayer.pause(); mixer.ramp = 1f; applyVolume() }
            } else super.pause()
        }
    }

    private fun buildPlayer(bitPerfect: Boolean): ExoPlayer {
        // Direct: no DSP between the decoder and AudioTrack (Android's mixer may still resample, so this is NOT claimed bit-perfect).
        // Processing: EQ in the chain (float output off, because Android skips processors when float output is used).
        val procs: Array<AudioProcessor> = if (bitPerfect) emptyArray() else arrayOf(eq)
        val factory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(c: android.content.Context, floatOut: Boolean, tunnel: Boolean): AudioSink =
                OutputInfoSink(DefaultAudioSink.Builder(c).setAudioProcessors(procs).setEnableFloatOutput(bitPerfect)
                    .setEnableAudioTrackPlaybackParams(false).build())
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        val p = ExoPlayer.Builder(this, factory)
            .setAudioAttributes(AA, !prefs.mixWithOthers)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { island?.poke(); refreshWidget(); updateShake(); updateSleep(); syncTickers(); listenPlayState(isPlaying); if (!isPlaying) { saveQueuePos(); com.khaas.player.data.Backup.auto(this@PlaybackService) } }
            override fun onPositionDiscontinuity(o: Player.PositionInfo, n: Player.PositionInfo, reason: Int) { kickFade(); refreshWidget() }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) { refreshWidget() }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { island?.poke(); refreshWidget(); watchFav(); trackPlay(); saveQueuePos(); kickFade(); listenSwitch() }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { refreshLayout() }
            override fun onRepeatModeChanged(repeatMode: Int) { refreshLayout() }
            override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
                if (prefs.stopOnZeroVolume && (volume == 0 || muted) && p.isPlaying) p.pause()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // "end of track" sleep timer: the player paused itself at the end of the song; the timer is spent
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleepEndOfTrack) {
                    sleepEndOfTrack = false; p.setPauseAtEndOfMediaItems(false)
                }
                // right after an engine switch, ignore a stray focus-loss so the music keeps going
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS &&
                    SystemClock.elapsedRealtime() < keepPlayingUntil) p.playWhenReady = true
            }
            override fun onPlayerError(error: PlaybackException) {
                lastError = "${error.errorCodeName}: ${error.message}"
                if (builtBitPerfect == false) {          // processing engine failed => go back to bit-perfect and keep playing
                    dspBlocked = true
                    scope.launch { swapPlayer(true) }
                }
            }
        })
        p.setPlaybackParameters(PlaybackParameters(prefs.speed, prefs.pitch))
        p.setSkipSilenceEnabled(prefs.skipSilence)
        p.setPauseAtEndOfMediaItems(sleepEndOfTrack)
        engineText = if (bitPerfect) (if (dspBlocked) "Direct output (EQ engine failed, see error)" else "Direct output · no DSP in Khaas") else "Processing · EQ available"
        return p
    }

    private fun refreshWidget() {
        // no widget on the home screen = no cover decoding, no work at all
        val hasWidget = android.appwidget.AppWidgetManager.getInstance(this)
            .getAppWidgetIds(android.content.ComponentName(this, com.khaas.player.widget.PlayerWidget::class.java)).isNotEmpty() ||
            com.khaas.player.widget.MoreWidgets.anyPlaced(this)
        if (!hasWidget) { widgetJob?.cancel(); widgetProgressJob?.cancel(); return }
        widgetJob?.cancel()
        widgetJob = scope.launch {
            val item = player.currentMediaItem
            val md = item?.mediaMetadata
            val id = item?.mediaId?.toLongOrNull()
            val bmp = if (id == null) null
                else if (widgetArtId == id) widgetArt
                else withContext(Dispatchers.IO) {
                    runCatching { contentResolver.loadThumbnail(audioUri(id), Size(512, 512), null) }.getOrNull()
                }.also { widgetArtId = id; widgetArt = it }
            PlayerWidget.update(this@PlaybackService, md?.title?.toString() ?: "Khaas", md?.artist?.toString() ?: "", player.isPlaying, bmp, player.currentPosition, player.duration)
        }
    }

    /** The stillness sensor only runs while music is actually playing (no battery cost otherwise), and restarts its clock each time playback resumes. */
    private fun updateSleep() {
        val on = sleepWanted && player.isPlaying
        if (on && sleep == null) sleep = SleepDetector(this) { fadeAndPause() }.also { it.minutes = sleepMin; it.start() }
        else if (on) sleep?.minutes = sleepMin
        else { sleep?.stop(); sleep = null }
    }

    private fun updateShake() {
        val on = shakeWanted && player.isPlaying
        if (on && shake == null) shake = ShakeDetector(this) { player.seekToNextMediaItem() }.also { it.start() }
        else if (!on) { shake?.stop(); shake = null }
    }

    override fun onCreate() {
        super.onCreate()
        com.khaas.player.nativecore.KhaasCore.loaded     // loads libkhaas_core.so now, not on the audio thread at the first buffer
        val store = SettingsStore(this)
        player = buildPlayer(false); builtBitPerfect = false
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        thumbBitmapLoader = ThumbBitmapLoader(this)
        session = MediaSession.Builder(this, FadingPlayer(player)).setBitmapLoader(thumbBitmapLoader!!).setSessionActivity(open).setCallback(callback).build()
        refreshLayout(); watchFav(); trackPlay()
        scope.launch {
            com.khaas.player.settings.ExtraStore.flow(this@PlaybackService).distinctUntilChanged().collect { x -> extraPrefs = x; updateLockWatch() }
        }
        island = IslandHost(this) { session?.player ?: player }.also { it.start() }
        // No permanent loops: the queue saver and the fade automation only exist while music is playing (see syncTickers).
        scope.launch {
            store.flow.distinctUntilChanged().collect { p ->
                prefs = p; updateLockWatch()
                val key = listOf(p.bitPerfect, p.eqEnabled, p.eqGains, p.preampDb, p.fadeSec, p.shakeSkip, p.lite, p.sleepDetect,
                    p.sleepMinutes, p.mixWithOthers, p.speed, p.pitch, p.skipSilence, p.notifBtns, p.notifStyle)
                if (key == lastAudioKey) return@collect
                lastAudioKey = key
                if (lastPrefBp != p.bitPerfect) { dspBlocked = false; lastPrefBp = p.bitPerfect }
                val want = p.bitPerfect || dspBlocked
                if (builtBitPerfect != want) swapPlayer(want)
                eq.bypass = !p.eqEnabled; eq.set(p.eqGains, p.preampDb);
                fadeMs = if (p.bitPerfect) 0L else p.fadeSec * 1000L
                if (fadeMs == 0L) { mixer.ramp = 1f; applyVolume() }
                shakeWanted = p.shakeSkip && !p.lite
                updateShake()
                sleepWanted = p.sleepDetect; sleepMin = p.sleepMinutes
                updateSleep()
                // live playback options (also re-applied to every new player in buildPlayer)
                player.setAudioAttributes(AA, !p.mixWithOthers)
                player.setPlaybackParameters(PlaybackParameters(p.speed, p.pitch))
                player.setSkipSilenceEnabled(p.skipSilence)
                applyNotifStyle(p.notifStyle)
                refreshLayout()
                kickFade()
            }
        }
    }

    // ----- private listening log: counts real listening time, no timers (it only does arithmetic at play / pause / skip) -----
    private var listenId: Long? = null
    private var listenStart = 0L

    private fun listenFlush(stillPlaying: Boolean) {
        val id = listenId; val t0 = listenStart
        val now = SystemClock.elapsedRealtime()
        listenStart = if (stillPlaying) now else 0L
        if (id == null || t0 == 0L || !prefs.trackListening) return
        val d = now - t0
        if (d < 1000L) return
        val day = java.time.LocalDate.now().toEpochDay()
        scope.launch(Dispatchers.IO) { runCatching { db.listen().add(day, id, d) } }
    }
    private fun listenFlushNow(): Job? {                 // service is ending: write once, on a scope that outlives the service
        val id = listenId; val t0 = listenStart
        if (id == null || t0 == 0L || !prefs.trackListening) return null
        val d = SystemClock.elapsedRealtime() - t0; listenStart = 0L
        if (d < 1000L) return null
        val day = java.time.LocalDate.now().toEpochDay()
        val dao = db.listen()
        return finalWrites.launch { runCatching { dao.add(day, id, d) } }
    }
    private fun listenSwitch() { listenFlush(false); listenId = currentId(); if (player.isPlaying) listenStart = SystemClock.elapsedRealtime() }
    private fun listenPlayState(playing: Boolean) {
        if (playing) { if (listenId == null) listenId = currentId(); if (listenStart == 0L) listenStart = SystemClock.elapsedRealtime() }
        else listenFlush(false)
    }

    // ----- notification style: Android's own media card, or the Khaas notification -----
    private var notifStyleApplied: String? = null
    private fun applyNotifStyle(style: String) {
        if (notifStyleApplied == style) return
        val firstTime = notifStyleApplied == null
        notifStyleApplied = style
        val previousCustom = customNotificationProvider
        customNotificationProvider = if (style == "CUSTOM") KhaasNotificationProvider(this) else null
        setMediaNotificationProvider(
            customNotificationProvider
                ?: DefaultMediaNotificationProvider.Builder(this).build().also { it.setSmallIcon(R.drawable.ic_stat_khaas) }
        )
        if (previousCustom !== customNotificationProvider) previousCustom?.shutdown()
        // Swapping the provider alone does not re-post anything in media3, so the old card would stay until the next track / pause.
        // Re-post right now so the change in Settings is visible immediately. (Not on the very first call: nothing is showing yet.)
        val s = session
        if (!firstTime && s != null && s.player.mediaItemCount > 0) {
            runCatching { onUpdateNotification(s, s.player.isPlaying) }
        }
    }

    // ----- tickers that exist ONLY while music plays: paused / stopped = zero wake-ups -----
    private val playingFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
    private var fadeJob: Job? = null
    private var saveJob: Job? = null

    private fun syncTickers() {
        playingFlow.value = player.isPlaying
        kickFade()
        saveJob?.cancel(); saveJob = null
        widgetProgressJob?.cancel(); widgetProgressJob = null
        if (player.isPlaying) {
            saveJob = scope.launch { while (true) { delay(15_000); saveQueuePos(); listenFlush(true) } }
            val hasNowPlayingWidget = android.appwidget.AppWidgetManager.getInstance(this)
                .getAppWidgetIds(android.content.ComponentName(this, PlayerWidget::class.java)).isNotEmpty()
            if (hasNowPlayingWidget) widgetProgressJob = scope.launch {
                val power = getSystemService(android.os.PowerManager::class.java)
                var wasOff = false
                while (player.isPlaying) {
                    // Nobody can see the home screen while the screen is off: push nothing, only look again later (saves battery).
                    if (power?.isInteractive == false) { wasOff = true; delay(5_000); continue }
                    if (!wasOff) delay(3_000)          // right after the screen turns on the bar is refreshed at once
                    wasOff = false
                    PlayerWidget.updateProgress(this@PlaybackService, player.currentPosition, player.duration)
                }
            }
        }
    }

    /** Volume automation. Mid-track it sleeps until the next fade zone starts instead of waking 10x per second. */
    private fun kickFade() {
        fadeJob?.cancel(); fadeJob = null
        if (fadeMs <= 0 || !player.isPlaying) return
        fadeJob = scope.launch {
            while (true) {
                applyVolume()
                val d = player.duration; val pos = player.currentPosition
                val wait = when {
                    d <= 0 -> 500L
                    pos < fadeMs || d - pos <= fadeMs -> 100L
                    else -> ((d - fadeMs - pos) / maxOf(player.playbackParameters.speed, 1f)).toLong().coerceIn(100L, 30_000L)
                }
                delay(wait)
            }
        }
    }

    /** Switches engine without losing the queue, position or playing state. Session player is set BEFORE releasing old, so there's no gap. */
    private fun swapPlayer(bitPerfect: Boolean) {
        val old = player
        val items = (0 until old.mediaItemCount).map { old.getMediaItemAt(it) }
        val idx = old.currentMediaItemIndex; val pos = old.currentPosition
        val wantPlay = old.playWhenReady
        val shuffle = old.shuffleModeEnabled; val repeat = old.repeatMode
        val np = buildPlayer(bitPerfect)
        player = np; builtBitPerfect = bitPerfect
        np.shuffleModeEnabled = shuffle; np.repeatMode = repeat
        if (items.isNotEmpty()) np.setMediaItems(items, idx, pos)
        // Set session player BEFORE releasing old, so there's no gap
        session?.player = FadingPlayer(np)
        watchFav()
        if (items.isNotEmpty()) {
            keepPlayingUntil = SystemClock.elapsedRealtime() + 4000
            np.prepare(); np.playWhenReady = wantPlay
        }
        old.release()
    }

    private fun cancelSleepFade() { sleepJob?.cancel(); sleepJob = null; mixer.sleep = 1f }

    /** Sleep fade: equal-power curve through the shared mixer, so it never fights the track-edge or pause ramps. */
    private fun fadeAndPause() {
        if (!player.isPlaying || sleepJob?.isActive == true) return
        sleepJob = scope.launch {
            val steps = 40
            for (i in 1..steps) { mixer.sleep = GainMixer.sleepGain(i / steps.toFloat()); applyVolume(); delay(250) }
            player.pause(); mixer.sleep = 1f; mixer.ramp = 1f; applyVolume()
        }
    }

    // ----- notification buttons / custom commands / resume after restart -----
    private fun btn(icon: Int, name: String, action: String): CommandButton =
        CommandButton.Builder().setDisplayName(name).setIconResId(icon).setSessionCommand(SessionCommand(action, Bundle.EMPTY)).build()

    private fun buildLayout(): ImmutableList<CommandButton> {
        val list = prefs.notifBtns.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2).mapNotNull { k ->
            when (k) {
                "HEART" -> btn(if (curFav) R.drawable.ic_heart_filled else R.drawable.ic_heart, "Favourite", PlaybackCmd.FAV)
                "SHUFFLE" -> btn(if (player.shuffleModeEnabled) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle, "Shuffle", PlaybackCmd.SHUFFLE)
                "REPEAT" -> btn(when (player.repeatMode) {
                    Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
                    Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_on
                    else -> R.drawable.ic_repeat
                }, "Repeat", PlaybackCmd.REPEAT)
                "CLOSE" -> btn(R.drawable.ic_close, "Close", PlaybackCmd.EXIT)
                else -> null
            }
        }
        return ImmutableList.copyOf(list)
    }

    private fun refreshLayout() { session?.setCustomLayout(buildLayout()) }

    private fun currentId(): Long? = player.currentMediaItem?.mediaId?.toLongOrNull()

    /** Follows the heart state of the playing song, so the notification button always shows the truth. */
    private fun watchFav() {
        favJob?.cancel()
        val id = currentId()
        if (id == null) { curFav = false; refreshLayout(); return }
        favJob = scope.launch { db.stats().favFlow(id).collect { curFav = it.firstOrNull() == true; refreshLayout() } }
    }

    private fun toggleFav() {
        val id = currentId() ?: return
        scope.launch(Dispatchers.IO) { db.stats().toggleFav(id) }
    }

    /** A song counts as played after 30 s of actual listening (or half of a short song). */
    private fun trackPlay() {
        countJob?.cancel()
        val id = currentId() ?: return
        countJob = scope.launch {
            var played = 0L
            while (true) {
                playingFlow.first { it }                              // paused = suspended, no timer at all
                val d = player.duration
                val need = if (d > 0) minOf(30_000L, d / 2) else 30_000L
                val t0 = SystemClock.elapsedRealtime()
                val reached = kotlinx.coroutines.withTimeoutOrNull((need - played).coerceAtLeast(1L)) { playingFlow.first { !it } } == null
                played += SystemClock.elapsedRealtime() - t0
                if (reached || played >= need) { withContext(Dispatchers.IO) { db.stats().bumpPlay(id, System.currentTimeMillis()) }; break }
            }
        }
    }

    private fun saveQueuePos() { val id = currentId() ?: return; QueueStore.savePos(this, id, player.currentPosition) }

    private fun cancelSleepTimer() {
        timerJob?.cancel(); timerJob = null; sleepAtMs = 0L
        if (sleepEndOfTrack) { sleepEndOfTrack = false; player.setPauseAtEndOfMediaItems(false) }
    }

    /** minutes > 0: fade out and pause after that long; -1: pause when the current song ends; 0: cancel. */
    private fun startSleepTimer(minutes: Int) {
        cancelSleepTimer()
        if (minutes == -1) { sleepEndOfTrack = true; player.setPauseAtEndOfMediaItems(true) }
        else if (minutes > 0) {
            val ms = minutes * 60_000L
            sleepAtMs = SystemClock.elapsedRealtime() + ms
            timerJob = scope.launch { delay(ms); sleepAtMs = 0L; fadeAndPause() }
        }
    }

    private fun exitNow() {
        if (exiting) return
        exiting = true
        val lastListen = listenFlushNow(); saveQueuePos(); cancelSleepTimer(); cancelSleepFade()
        widgetJob?.cancel()
        widgetProgressJob?.cancel()
        player.pause()
        runCatching { PlayerWidget.update(this, "Khaas", "Tap to open", false, null, 0L, 0L) }      // widget back to its idle look
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).cancelAll()   // the notification too
        // Drain queued ASS writes before Android destroys the service. Do not block the main thread.
        scope.launch(Dispatchers.IO) {
            lastListen?.join()
            com.khaas.player.lyrics.AssStore.flush()
            withContext(Dispatchers.Main.immediate) { stopSelf() }
        }
    }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // Every app may connect and use the normal transport controls (Bluetooth, headsets, watches, assistants). Khaas's own
            // commands change state (and EXIT stops the player), so only Khaas, the system and trusted controllers get them.
            val trusted = controller.uid == android.os.Process.myUid() ||
                session.isMediaNotificationController(controller) || controller.isTrusted
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            SessionPolicy.customCommands(trusted).forEach { cmds.add(SessionCommand(it, Bundle.EMPTY)) }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(cmds.build()).build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                PlaybackCmd.FAV -> toggleFav()
                PlaybackCmd.SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                PlaybackCmd.REPEAT -> player.repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                PlaybackCmd.EXIT -> exitNow()
                PlaybackCmd.SLEEP -> startSleepTimer(args.getInt("min", 0))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** Media button / Bluetooth "play" after a reboot or after the app was killed: rebuild the saved queue. */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val f = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                try {
                    val saved = QueueStore.load(this@PlaybackService)
                    if (saved == null) { f.setException(UnsupportedOperationException("No saved queue")); return@launch }
                    val w = QueueWindow(saved.ids, saved.index)
                    val items = db.itemsFor(w.initialRange.map { saved.ids[it] })
                    if (items.isEmpty()) f.setException(UnsupportedOperationException("Saved queue is empty"))
                    else f.set(MediaSession.MediaItemsWithStartPosition(items, w.startOffset.coerceIn(0, items.size - 1), saved.posMs))
                } catch (e: Throwable) { f.setException(e) }
            }
            return f
        }
    }

    /** The screen-on receiver exists only while "Lock screen player" and "Show over other apps" are both on. */
    private fun updateLockWatch() {
        val want = prefs.lockScreenPlayer && extraPrefs.lockOverApp
        if (!want) { lockRx?.let { runCatching { unregisterReceiver(it) } }; lockRx = null; return }
        if (lockRx != null) return
        val rx = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) { showLockOverApp() }
        }
        androidx.core.content.ContextCompat.registerReceiver(this, rx, android.content.IntentFilter(Intent.ACTION_SCREEN_ON), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        lockRx = rx
    }

    /** Screen woke on the phone's lock screen while music plays and Khaas is not on screen: raise the lock-screen player over it. */
    private fun showLockOverApp() {
        if (!prefs.lockScreenPlayer || !extraPrefs.lockOverApp) return
        if (!player.isPlaying || AppState.foreground) return
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km?.isKeyguardLocked != true) return
        val intent = Intent(this, MainActivity::class.java).setAction(PlaybackCmd.LOCK_SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { startActivity(intent) }                                  // allowed on some phones; the notification below is the reliable route
        val nm = getSystemService(android.app.NotificationManager::class.java)
        runCatching {
            nm.createNotificationChannel(android.app.NotificationChannel("khaas_lock", "Lock screen player", android.app.NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false); setShowBadge(false)
            })
            val pi = PendingIntent.getActivity(this, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = androidx.core.app.NotificationCompat.Builder(this, "khaas_lock")
                .setSmallIcon(R.drawable.ic_stat_khaas).setContentTitle("Khaas").setContentText("Lock screen player")
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_CALL).setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                .setFullScreenIntent(pi, true).setAutoCancel(true).setTimeoutAfter(4000L).build()
            nm.notify(7107, n)
        }
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session
    override fun onTaskRemoved(i: Intent?) {
        if (prefs.exitOnClose) exitNow() else if (!player.playWhenReady) stopSelf()
    }
    override fun onDestroy() {
        lockRx?.let { runCatching { unregisterReceiver(it) } }; lockRx = null
        island?.stop(); listenFlushNow(); saveQueuePos(); scope.cancel(); cancelSleepFade(); sleep?.stop(); shake?.stop()
        session?.release(); session = null
        thumbBitmapLoader?.shutdown(); thumbBitmapLoader = null
        customNotificationProvider?.shutdown(); customNotificationProvider = null
        player.release()
        super.onDestroy()
    }
}
