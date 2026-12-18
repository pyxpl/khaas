# Khaas patch
Unzip over the project root (paths match the repo). New: AnimationRender, GlassBake, InstallStamp, SongFill, FxSprites, ReelGlassPack. Rest replace existing files.
- Glass precompute (Lens / Transparent): aurora + switch thumbs baked once, only moved.
- Reel ELRC edits and share cards: Lens Glass, Transparent Glass, Magenta Doodle, Spider-Verse. Library song fill per theme.
- First start of each install/update (every theme): all stickman/bean stories drawn on all CPU cores.
- Doodle / Spider-Verse: fps cap from Settings, freeze unless music plays and visible, and (FxSprites) every shape, the halftone and both webs are baked once to PNG in Khaas storage (LensCache, fresh per install, mirrored to your Khaas folder) and only loaded + blitted afterwards.
Not compiled here (no Android SDK): build once in CI and send me any error.
