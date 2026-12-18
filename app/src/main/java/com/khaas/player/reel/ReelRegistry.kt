package com.khaas.player.reel

/**
 * Every template Khaas shows in the reel picker. Templates are stateless singletons: a new one only has to extend
 * [ReelTemplate] and be added here; the player, the picker and the saved choice pick it up without any other change.
 *
 * Curation rule: a style is listed only if the TYPE itself performs (per-word / per-letter motion, physics, camera,
 * glitch, reveal). Styles that were just a decorated backdrop with a fade-in lyric were taken out of the picker.
 * Their source classes are still in the project (see UPDATE-NOTES-REEL.md) but are no longer registered.
 */
object ReelTemplates {
    val all: List<ReelTemplate> by lazy {
        listOf(
            // TYPOGRAPH is the default (first).
            TypographTemplate(),
            // Word-timed karaoke for enhanced-LRC (ELRC) lyrics: the first swipe from the default.
            ElrcSweepTemplate(),
            // Exclusive ELRC edits of the four themed looks. Like every other edit, any theme can use them.
            LensGlassElrcTemplate(), ClearGlassElrcTemplate(), DoodleElrcTemplate(), SpiderElrcTemplate(),
            // Lovers: cut-out couples that move in front of a credits-roll lyric, pictures that slide in over each other, blooming flowers.
            LoversTemplate(),
            // Studio pack: follow-spot, marker highlighter, handwritten Polaroid stack, waveform rider, pastel aesthetic.
            StageLightTemplate(), HighlighterTemplate(), SnapshotTemplate(), WaveRiderTemplate(), AestheticTemplate(),
            // Duo pack: an original woman and man, each daydreaming about the other, hearts swelling, lyric in the thought bubble.
            ThinkingOfHimTemplate(), ThinkingOfHerTemplate(),
            // Lyrics as a text conversation: iMessage and WhatsApp looks, typing dots, read receipts.
            IMessageChatTemplate(), WhatsAppChatTemplate(),
            // VS Code-inspired coding lyrics with ELRC typing, editor focus and terminal output.
            CodeLyricsTemplate(),
            // Scene pack for word-timed lyrics: stars joined into constellations, a card with the lyric around its border, and lyrics behind mountains / lakes / bridges.
            ConstellationTemplate(), BorderCardTemplate(), ScenicTemplate(),
            ChalkboardTemplate(), GraffitiTemplate(),
            // Kinetic-typography pack: the Instagram / CapCut style edits, reached by the first swipes.
            WordSlamTemplate(), SplitFlapTemplate(), LetterPopTemplate(), KaraokeBarTemplate(), SlotRollTemplate(),
            EchoZoomTemplate(), AssembleTemplate(), TickerWallTemplate(), CameraFocusTemplate(), SpeedStackTemplate(),
            // Beat-hit zoom edit.
            VelocityEditTemplate(),
            // Physics-led styles.
            SwarmTemplate(), SwingTemplate(), WaterTemplate(), BalloonTemplate(), DominoTemplate(),
            // Motion styles with real per-word movement.
            GravityTypeTemplate(), FractureTemplate(), ElasticTypeTemplate(), WaveTypeTemplate(), ParticleVortexTemplate(),
            // Classics that have their own choreography.
            KineticTemplate(), GlitchTemplate(), ScrambleTemplate(), KindleTemplate(), NewspaperTemplate(),
            TypewriterTemplate(), OrbitTemplate(), GlowTemplate(), PulseTemplate(), EditorialTemplate()
        )
    }
    const val DEFAULT = "TYPOGRAPH"
    fun byId(id: String?): ReelTemplate = all.firstOrNull { it.id == id } ?: all.first()
    fun indexOf(id: String?): Int = all.indexOfFirst { it.id == id }.coerceAtLeast(0)
    fun next(id: String?, step: Int): ReelTemplate = all[Math.floorMod(indexOf(id) + step, all.size)]
}
