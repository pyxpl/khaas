package com.khaas.player.playback

/** Custom session commands (notification buttons + app -> service requests). */
object PlaybackCmd {
    const val FAV = "khaas.fav"
    const val SHUFFLE = "khaas.shuffle"
    const val REPEAT = "khaas.repeat"
    const val EXIT = "khaas.exit"
    const val SLEEP = "khaas.sleep"        // args: "min" = minutes, 0 = cancel, -1 = end of current track

    // Actions launched by the expanded Khaas notification. They open the app at the relevant player feature.
    const val NOTIF_UP_NEXT = "com.khaas.player.action.NOTIF_UP_NEXT"
    const val NOTIF_DOWNLOAD_LYRICS = "com.khaas.player.action.NOTIF_DOWNLOAD_LYRICS"
    const val NOTIF_EDIT_LYRICS = "com.khaas.player.action.NOTIF_EDIT_LYRICS"

    /** Sent by the "Quick" home-screen widget: shuffle the whole library. */
    const val WIDGET_SHUFFLE = "com.khaas.player.action.WIDGET_SHUFFLE"

    /** Sent by the playback service when the screen wakes on the phone's lock screen while music plays and Khaas is in the background. */
    const val LOCK_SHOW = "com.khaas.player.action.LOCK_SHOW"
}
