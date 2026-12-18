package com.khaas.player.playback

/** Which of Khaas's own session commands a media controller may use. Pure, so it is unit tested. */
object SessionPolicy {
    private val khaasCommands = listOf(PlaybackCmd.FAV, PlaybackCmd.SHUFFLE, PlaybackCmd.REPEAT, PlaybackCmd.EXIT, PlaybackCmd.SLEEP)
    fun customCommands(trusted: Boolean): List<String> = if (trusted) khaasCommands else emptyList()
}
