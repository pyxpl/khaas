package com.khaas.player.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared foreground signal for Compose visuals and suspendable background pollers. */
object AppState {
    var foreground by mutableStateOf(false)
        private set

    /** True while the full-screen lyric reel covers the player; underlying motion should stop. */
    var reelOpen by mutableStateOf(false)
        private set

    /** True while the full player covers the tab screens. Home pauses motion and background refreshes. */
    var playerOpen by mutableStateOf(false)
        private set

    fun updatePlayerOpen(value: Boolean) {
        if (playerOpen != value) playerOpen = value
    }

    fun updateReelOpen(value: Boolean) {
        if (reelOpen != value) reelOpen = value
    }

    /** True only while the main tab pager is being dragged or settling. Also observed by the separate island ComposeView. */
    var pagerMoving by mutableStateOf(false)
        private set

    /** True while the Games screen is open. Everything underneath is taken out of composition so the game owns the CPU. */
    var gameOpen by mutableStateOf(false)
        private set

    fun updateGameOpen(value: Boolean) {
        if (gameOpen != value) gameOpen = value
    }

    private val _foregroundFlow = MutableStateFlow(false)
    val foregroundFlow = _foregroundFlow.asStateFlow()

    fun updateForeground(value: Boolean) {
        foreground = value
        _foregroundFlow.value = value
    }

    /** True while any list on the main screens is being dragged or flung. Read ONLY inside draw / layer blocks (never in composition). */
    var listScrolling by mutableStateOf(false)
        private set

    fun updateListScrolling(value: Boolean) { if (listScrolling != value) listScrolling = value }

    fun updatePagerMoving(value: Boolean) {
        pagerMoving = value
    }
}
