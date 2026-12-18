# Khaas: Rust core, security hardening, first-run defaults

## Rust core (this round)

**Status: built and tested on a computer. Not built as an Android app, not run on a phone.** There is no Android SDK or NDK
here. The first GitHub Actions run is the first real Android build; the numbers below are from a JVM on a computer, not from
your Realme 8 5G.

### What moved to Rust, and what did not
| Part | Where | Decision | Why |
|---|---|---|---|
| Equalizer biquads (16-bit, 24-bit, 32-bit, float) | `rust/khaas-core/src/eq.rs` | **Rust** | Output is bit-identical to Kotlin; 1.7x to 2.3x faster on the computer |
| FLAC frame encoder | `flac_enc.rs` | **Rust** | Files are byte-identical to the Kotlin encoder; 1.5x faster |
| FLAC frame decoder | `flac_dec.rs` | **Rust** | Samples identical; 1.8x faster (Khaas plays six stems at once) |
| Envelope filter and waveform peaks | `analyze.rs` | **Rust** | Results identical; 2.8x faster on a 4-minute track |
| Resampler (`Resample16k`) | Kotlin | **Kept** | Already 31x faster after last round; not re-measured against Rust on a phone, as you asked |
| Stem overlap-add, mixer, PCM conversion in `Stems.kt` | Kotlin | **Kept** | A few million operations per window next to an ONNX run of seconds: not measurable |
| Reel physics (`ReelPhysics.kt`) | Kotlin | **Kept** | Not called by the app at runtime (only by tests); even 80 bodies take 3.4 ms once per lyric line |
| Waveform bucketing, normalisation | Kotlin | **Kept** | 160 values; calling Rust would cost more than the work |
| Loudness RMS (256 samples) | Kotlin | **Kept** | Trivial |
| Lyrics parsers, tags, ASS | Kotlin | **Kept** | No proven bottleneck (as you asked) |
| Compose, themes, Reels drawing, share cards, stickmen | Kotlin | **Untouched** | Visual freeze |
| Whisper | C++ | **Untouched** | |
| ONNX Runtime and model checks | | **Untouched** | |

### Measured on a computer (JVM, identical input, best of several runs)
| Operation | Kotlin | Rust | Speed-up |
|---|---|---|---|
| EQ, 10 bands, 16-bit stereo, 10,000 buffers of 4096 frames | 1432 ms | 837 ms | 1.7x |
| EQ, float | 1611 ms | 720 ms | 2.2x |
| EQ, 24-bit | 1879 ms | 883 ms | 2.1x |
| FLAC encode, 4 min stereo | 967 ms | 644 ms | 1.5x |
| FLAC decode, 4 min stereo (one stem) | 304 ms | 166 ms | 1.8x |
| Waveform and envelope analysis, 4 min stereo | 99 ms | 36 ms | 2.8x |

Not measured: CPU use, battery, temperature, peak memory (the Rust side keeps small fixed scratch buffers and allocates
nothing per EQ buffer), and everything on a phone. A JVM on a computer is usually faster than Android's runtime, so phone
gains from moving work to compiled code should be at least this large. That is an expectation, not a result.

### How it works
- `rust/khaas-core`: one crate, **no third-party crates**, pinned compiler (1.99.1), `Cargo.lock` committed. Safe Rust
  except `src/ffi.rs`, which turns pointers into slices after checking lengths and catches panics (`#![deny(unsafe_op_in_unsafe_fn)]`).
- `app/src/main/cpp/core`: a 100-line C file for JNI (checked against the real `jni.h`) and the CMake file that runs
  `cargo build` and links the result into `libkhaas_core.so` for arm64-v8a only. It is included from the existing
  `CMakeLists.txt`, so Gradle builds it with everything else. Nothing prebuilt is committed.
- `nativecore/KhaasCore.kt`: loads the library, `KhaasCore.enabled` is the rollout switch, and it switches itself off after
  eight refusals in a row. Every caller keeps its Kotlin code and uses it whenever Rust says no (library missing,
  switch off, heap buffer, bad sizes). So a native problem can only make Khaas slower, not stop playback.
- The EQ coefficients and filter state stay in Kotlin (the coefficient maths uses `sin`/`cos`, which could differ in the
  last digit between libraries), so either side can process the next buffer. The FLAC window is also passed in from Kotlin.
- The library is loaded when the playback service starts, not on the audio thread.
- No network, no logging, no threads, no locks in the Rust code.

### How correctness was checked (all on the computer)
- `NativeParityTests`: 8 tests that run both implementations and compare bit for bit: EQ in 4 formats x 4 channel counts x
  5 sample rates with settings changes mid-stream, full-scale, NaN and tie-rounding inputs; FLAC files byte-identical to
  Kotlin's for 16 lengths x 8 signal types; both decoders agree; random seeking; 250 damaged or truncated files give the same
  result in both readers; the analysis loop; bad arguments to every native call are refused without crashing.
- The reference `flac` program decodes the Rust-written files and returns identical samples.
- I deliberately broke the Rust code in two places and confirmed the tests failed (they did, after I added a tie-rounding test).
- `cargo test` (7 tests), `cargo clippy -- -D warnings` and `cargo fmt --check` pass. Total JVM tests: 204.
- The ARM64 build compiles with Rust 1.99.1. Its machine code uses 2-lane vector instructions for stereo and contains **no
  fused multiply-add**, which is what keeps results identical to Kotlin. A test link of the ARM64 code with the 16 KB flags gave 16 KB segment
  alignment (4 KB without them), using a Linux compiler, not the NDK.

### Not done in the Rust round
- Phone benchmarks, battery and thermal tests, playback/EQ/stems/Whisper/Reels runs on a device, screenshots of the five
  themes (the UI was not touched, but I could not take before/after pictures).
- `cargo-fuzz` targets and `cargo-audit` (there are no dependencies to audit; CI fails if one appears).
- The Android build itself: the NDK link (`-lunwind`), `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES`, and R8 are unverified until CI runs.
- 16 KB check of ONNX Runtime: the CI script reports it as a warning, separately from Khaas's own libraries.
- Porting `Stems.kt`'s overlap-add and `ReelPhysics`: not worthwhile (see table).

### Build and test Rust yourself
1. Install Rust from https://rustup.rs. The pinned version downloads automatically.
2. `cd rust/khaas-core` then `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test --locked`.
3. Gradle builds it automatically with the app (needs `cargo` on your PATH; on Windows rustup adds it).
4. For the Kotlin-versus-Rust tests: install a JDK and run
   `cmake -S app/src/main/cpp/core -B build/khaas-core-host -G Ninja -DCMAKE_BUILD_TYPE=Release && cmake --build build/khaas-core-host`
   (set `JAVA_HOME`), then `gradle testDebugUnitTest`. Without the library the parity tests are skipped; set
   `KHAAS_REQUIRE_NATIVE=1` to make that a failure (CI does). The FLAC interoperability test also needs the `flac` program.
5. To go back to pure Kotlin at runtime, set `KhaasCore.enabled = false`.

### Phone checklist (please do these)
Same phone, same build type, before and after: play with EQ on and off (listen for clicks), a stem separation, stem playback
and export, library waveform generation, a Whisper run; compare screenshots of all five themes, Player, Library, Settings and a
playing Reel. Use Perfetto or Simpleperf for CPU. The Rust work touched no Compose or drawing code.

### Files of this round
New: `rust/khaas-core/` (Cargo.toml, Cargo.lock, rust-toolchain.toml, src/lib.rs, eq.rs, flac_enc.rs, flac_dec.rs, analyze.rs, ffi.rs),
`app/src/main/cpp/core/` (CMakeLists.txt, khaas_core_jni.c), `nativecore/KhaasCore.kt`, `NativeParityTests.kt`,
`tools/check_16kb.sh`, `tools/bench/`, `.gitignore`.
Changed: `app/src/main/cpp/CMakeLists.txt` (one line), `app/build.gradle.kts`, `app/proguard-rules.pro`,
`playback/EqCore.kt`, `stems/FlacCodec.kt`, `data/AudioAnalysisDecoder.kt`, `lyrics/LyricAlign.kt` (`EnvelopeBuilder.addBlock`),
`playback/PlaybackService.kt` (one line), `.github/workflows/main1.yml`.
Delete: `tools/check_16kb.py` (replaced by the shell script), and the extra workflow and Dependabot files from before.

---

# Earlier rounds

## Read this before installing
The new APK will be signed with a new key, so Android will **not** install it over your current Khaas.
1. In the old app, make sure Khaas backup is on and back up now.
2. Check that `Khaas/backup/khaas-backup.json` exists on the phone and copy that folder to a computer.
3. Uninstall the old app, install the new one, allow "All files access", choose **Restore**.

## Manual steps
1. **Make a new keystore** (needs Java installed). Run this and answer the questions. Use one long password.

       keytool -genkeypair -v -keystore khaas-release.jks -alias khaas -keyalg RSA -keysize 4096 -validity 10000

   Keep the file and password somewhere safe. If you lose them you can never update the app.
2. **Turn it into text.**
   - Linux: `base64 -w0 khaas-release.jks > keystore.txt`
   - macOS: `base64 -i khaas-release.jks -o keystore.txt`
   - Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("khaas-release.jks")) > keystore.txt`
3. In your new GitHub repo: Settings > Secrets and variables > Actions > New repository secret. Create:
   - `KHAAS_KEYSTORE_BASE64`: the contents of keystore.txt
   - `KHAAS_KEYSTORE_PASSWORD`: your password
   - `KHAAS_KEY_ALIAS`: `khaas`
   - `KHAAS_KEY_PASSWORD`: the same password
4. Delete keystore.txt. Push the project. Never add the .jks file to the repo.
5. Run the workflows, fix or send back any compile error, then test on a phone (list below).

## Earlier verification (security and defaults work)
- 194 JVM tests pass on a computer: the 180 that passed before, plus 14 new ones. Some existing test files
  (DbQuery, GenreResolver, LyricsHub, Perf, ReelKinetic, SongProgress, TabGlide) need Android or were not
  compiled by this harness and have **not** been run.
- **The Android app has not been compiled or run.** No Android SDK was available. The first CI run is the real check.
- The first-run tests ran against a small stand-in for DataStore; CI runs them against the real library.

## Done
Security
- Keystore removed. Signing reads `KHAAS_*` environment variables or Gradle properties (`app/build.gradle.kts`, `main.yml`, `.gitignore`).
- Android cloud backup and device transfer are off (manifest, `data_extraction_rules.xml`). Khaas's own backup is unchanged.
- KRC inflate capped at 4 MB; animation cache capped at 64 MB with op codes checked; lyrics sidecars 8 MB; backup file 64 MB.
- Slow regular expressions on long input fixed (`LrcCore`, `LyricSources`, `Lyrics`, `Http`). Titles over 1,000 characters are now cut before cleaning.
- Only Khaas, the system and trusted controllers get favourite/shuffle/repeat/exit/sleep. Play, pause and skip stay open to all.
- ONNX session options are closed. `memtagMode="async"` added.
- PIN: the app has no PIN feature any more; a leftover old hash is now deleted at first start.

First-run defaults (`settings/FirstRunDefaults.kt`, only when no setting has ever been saved)
- `x_fullScreenApp` on, `x_defaultFonts` on, `x_peek` off, `x_waveSeek`, `x_islandWave`, `x_shWave` off,
  `lensFocusLyrics` on, `fps` = highest rate of the screen, `glassOpacity`, `lop`, `x_islandOpacity` = 0, `x_miniStyle` = ORB.
- These are all the opacity settings. `ol` and `lsp` are on/off switches and `lyricsArtBlur` is a blur.
- The island opacity slider now goes down to 0% (it stopped at 40%).

Speed
- `Resample16k` rewritten (precomputed filter, blocks, no boxing). On this computer, 4 minutes of audio:
  3.6 s before, 0.12 s after. Output differs by at most 6e-8 at common rates (1.7e-4 at an odd test rate, 37,123 Hz).
  Not measured on a phone, and it is only one part of the Whisper pipeline.

CI (one workflow: `.github/workflows/main1.yml`, runs on pushes to main)
- Android Gradle Plugin 8.5.0 to 8.5.2 for 16 KB packaging. There is no automatic 16 KB check.
- Opt-in benchmark module (`macrobenchmark/README.md`), never compiled.

## Check these on the phone
- **Readability at opacity 0 (likely problems, not seen on a screen):**
  - The expanded lyrics panel has no backing, so lyrics may sit on top of the player controls. Suggested fix: `lop` = 0.35.
  - The dynamic island (off by default) has no background, so white text may vanish over light apps. Suggested fix: 0.4.
- Focus lyrics only exists in Lens Glass (the default theme). Other themes never had it.
- "Optimized mode" still caps theme animations at 40 fps even with the screen at its maximum.
- A fixed maximum refresh rate uses more battery than "Auto".
- I read "DSP on max fps" as the screen refresh rate. There is no audio setting that fits.
- Notification buttons (both notification styles), Bluetooth and headset controls, widgets, sleep timer, Exit.
- Lyrics timing with Whisper, stem separation, `.lrc` files next to songs, backup and restore.

## Not done, and why
Waiting for your decision:
- **All-files access.** Still used. Android's folder picker cannot grant the storage root or the Download folder, so
  songs there would lose "lyrics and covers next to the music". Options: keep it (fine for an app you share yourself);
  move to a folder picker and accept that limit; or offer both.
- **Faster search.** Android 13 ships SQLite 3.32 and substring (trigram) search needs 3.34. Options: keep `LIKE`;
  bundle a newer SQLite (bigger APK); or use trigram on Android 14+ only. Search is unchanged.

Not attempted:
- Draw-time allocations, reel caching, share-card memory, bitmap audit, startup work, first-start bake, AGSL,
  `PlayerVM` split, shared memory budget: these need a compiler, a phone and baseline measurements.
- Rust core: see the Rust section above (done in the later round).
- Whisper CPU variants and KleidiAI, ONNX tuning, separate process for AI jobs, WorkManager scheduling.
- Encrypted backups (optional item). JankStats. Dependency scanning and SBOM.

## Suspected draw-time allocations (found by text search, not profiled)
Line numbers in `app/src/main/java/com/khaas/player/ui`:
`ThemePack.kt` 190, 487, 549 (and about 28 more); `GlassControls.kt` 89-111, 255, 310; `ThemeUi.kt` 378-397;
`LockScreen.kt` 485-501; `SongFill.kt` 91-102.

## Remaining risks
- Compile errors in Android-only code that host tests cannot see.
- ONNX Runtime 1.20 libraries may not be 16 KB aligned (not checked).
- `memtagMode` can turn a hidden native memory bug into a crash on phones that support memory tagging.
