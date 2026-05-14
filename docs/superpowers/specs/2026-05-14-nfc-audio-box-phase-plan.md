# NFC Audio Box — Phase Plan

**Date:** 2026-05-14
**Companion to:** `2026-05-14-nfc-audio-box-design.md`

Six phases. Each phase has a single owner per role. Per-phase chain: `implementer → code-reviewer → code-simplifier → validator → next phase`.

## Phase 1 — Project scaffold

**Goal:** Gradle project that builds, installs, and launches an empty Compose screen on a phone.

**Deliverables:**
- `settings.gradle.kts`, `build.gradle.kts` (root + app), `gradle/libs.versions.toml`
- Kotlin 1.9+, AGP 8.x, JDK 17, min SDK 26, target SDK 35
- Dependencies: Compose BOM, Material3, Navigation, Room, Media3 (ExoPlayer), Hilt, Coroutines
- `AndroidManifest.xml` with all permissions from design §9
- `NfcAudioApp` (Hilt `@HiltAndroidApp`)
- `MainActivity` with empty Compose theme
- `.gitignore`, `README.md` (skeleton)

**Done when:** `./gradlew assembleDebug` succeeds and the APK installs and shows a blank screen.

## Phase 2 — Data layer

**Goal:** Persist `AudioFile` and `TagMapping`; copy imported files into app-private storage.

**Deliverables:**
- `data/db/AudioFile.kt`, `TagMapping.kt`, `Source.kt` (entities per design §5)
- `data/db/AudioFileDao.kt`, `MappingDao.kt` (CRUD + `findMappingForUid` returning `Flow`)
- `data/db/AppDatabase.kt` + Hilt `DatabaseModule`
- `data/repo/Repository.kt`
- `data/storage/AudioStorage.kt` — copies a content URI into `filesDir/audio/<uuid>.<ext>`, returns the new file URI
- Unit tests: hex encoding, repository wiring
- Instrumented tests: DAO insert/query/delete, FK cascade on `AudioFile` delete

## Phase 3 — Audio playback

**Goal:** Foreground service can play any local audio URI on demand.

**Deliverables:**
- `audio/PlaybackService.kt` — Foreground Service, `foregroundServiceType="mediaPlayback"`, hosts `ExoPlayer`, manages notification ("Idle" / "Playing: <title>"), holds wake lock during playback
- `audio/PlaybackController.kt` — `play(audioFile: AudioFile)`, `stop()`; binds/starts the service; replace-and-play-once semantics
- Audio focus handling: `AUDIOFOCUS_GAIN` on play; pause on `AUDIOFOCUS_LOSS_TRANSIENT`; stop on permanent loss
- Unit tests: controller state transitions (mocked service binder)

## Phase 4 — NFC + recording

**Goal:** Detect NFC tags in foreground; record audio to app-private storage.

**Deliverables:**
- `nfc/NfcReaderController.kt` — registers `enableReaderMode` in `onResume` with `FLAG_READER_NFC_A | FLAG_READER_NFC_B | FLAG_READER_SKIP_NDEF_CHECK`; emits UID hex via `Flow`
- `nfc/PairingController.kt` — state machine: `Idle` ↔ `Pairing(audioFileId)`; on tag scan in `Pairing`, upserts mapping and returns to `Idle`
- `nfc/UidHex.kt` — `ByteArray.toLowercaseHex()`
- Debug deep link `nfcaudio://debug/simulate-tag/<uidHex>` (debug build flavor only) routed through the same code path as a real scan
- `recording/AudioRecorder.kt` — `MediaRecorder` wrapper writing AAC into `filesDir/audio/<uuid>.m4a`; throws on permission denied
- Unit tests: hex encoding round-trip, `PairingController` state machine

## Phase 5 — UI

**Goal:** Parent can import/record audio, pair tags; play screen reacts to scans.

**Deliverables:**
- `ui/library/LibraryScreen.kt` — list of `AudioFile`s with their mappings, "Import" (SAF picker), "Record" (mic flow), "Pair tag" (enters pairing mode for that file), "Delete"
- `ui/play/PlayScreen.kt` — full-screen current-track view; subscribes to `NfcReaderController`'s tag flow; on scan, looks up mapping and calls `PlaybackController.play()`; shows "Unknown tag" banner on miss
- `ui/MainActivity.kt` — `NavHost` with `play` and `library` routes; default route `play`
- `ui/theme/` — Material3 dark theme (low-light friendly for the box)
- Manual test: import a file → pair a tag → switch to PlayScreen → scan → audio plays

## Phase 6 — Always-on + boot + polish

**Goal:** Phone-in-a-box reality: stays running, auto-launches, doesn't get killed.

**Deliverables:**
- `boot/BootReceiver.kt` — `RECEIVE_BOOT_COMPLETED` → starts `MainActivity` with `FLAG_ACTIVITY_NEW_TASK`
- `MainActivity` enhancements: `FLAG_KEEP_SCREEN_ON`, `setShowWhenLocked(true)`, `setTurnScreenOn(true)`, brightness ≈ 0.05
- First-launch flow: request `POST_NOTIFICATIONS`, `RECORD_AUDIO`, prompt for "Ignore battery optimizations"
- Final `README.md` with setup steps for parent (sideload, grant permissions, mount in box)
- Manual end-to-end test pass

## Out of scope across all phases

Per design §14 — volume control, history, cloud backup, multi-track per tag, iOS.
