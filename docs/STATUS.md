# Status & remaining work

**Last updated:** 2026-05-14

## Done

| Phase | Scope | Notes |
|---|---|---|
| 1 — Scaffold | Gradle project, Compose shell, Hilt application, manifest permissions | Builds and launches blank screen |
| 2 — Data layer | Room entities (`AudioFile`, `TagMapping`), DAOs, `Repository`, `AudioStorage` (SAF import + on-disk lifecycle), instrumented FK-cascade test | `AudioFileDao.insert` uses `OnConflictStrategy.ABORT` to prevent silent cascade-wipe of mappings on UUID collision; failed imports roll back the on-disk file |
| 3 — Audio playback | `PlaybackService` (foreground, mediaPlayback, ExoPlayer), `PlaybackController` (bind + start, replace-and-play-once, single-slot pendingPlay), audio focus, wake lock, notification state machine (IDLE/PLAYING/PAUSED) | `PlaybackController` re-binds on service disconnect (memory pressure recovery); transient audio focus loss including `CAN_DUCK` is treated as a hard pause and reflected in the notification |

Each completed phase has a code-review report under `docs/reviews/phase-N-review.md`.

## Remaining

### Phase 4 — NFC + recording

- `nfc/UidHex.kt` — `ByteArray.toLowercaseHex()` extension
- `nfc/NfcReaderController.kt` — `enableReaderMode` in `MainActivity.onResume` with `FLAG_READER_NFC_A | FLAG_READER_NFC_B | FLAG_READER_SKIP_NDEF_CHECK | FLAG_READER_NO_PLATFORM_SOUNDS`; emits UID hex via `Flow`. Reader callback fires on a binder thread — must dispatch back to main before invoking `PlaybackController.play`
- `nfc/PairingController.kt` — state machine `Idle ↔ Pairing(audioFileId)`; on tag scan in `Pairing`, upserts mapping and returns to `Idle`
- Debug-only deep link `nfcaudio://debug/simulate-tag/<uidHex>` routed through the same code path as a real scan (handler in `MainActivity`, gated on `BuildConfig.DEBUG`)
- `recording/AudioRecorder.kt` — `MediaRecorder` wrapper writing AAC into `filesDir/audio/<uuid>.m4a`; throws on permission denied; pipes the resulting file into the same `AudioStorage`-style row + on-disk pairing
- Unit tests: hex round-trip, `PairingController` state machine

### Phase 5 — UI

- `ui/library/LibraryScreen.kt` — list of `AudioFile`s with import (SAF) / record (mic) / delete actions and "Pair tag" affordance per row
- `ui/play/PlayScreen.kt` — large status card reacting to scans (currently-playing title, tap-to-stop, plain "scan a tag" idle state)
- `MainActivity` — Compose `NavHost` with `library` ↔ `play` routes
- `ui/theme/Theme.kt` — Material3 dark theme tuned for low ambient brightness
- First-launch permission flow: `RECORD_AUDIO`, `POST_NOTIFICATIONS` (API 33+), backstop for missing NFC hardware

### Phase 6 — Always-on, boot, polish

- `system/BootReceiver.kt` — `RECEIVE_BOOT_COMPLETED` to relaunch `MainActivity` (`FLAG_ACTIVITY_NEW_TASK`)
- `MainActivity.onCreate` — `setShowWhenLocked(true)`, `setTurnScreenOn(true)`, `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`, `screenBrightness ≈ 0.05f`
- Final README pass: feature list, screenshots, NFC sticker compatibility table, parent-mode quickstart
- Optional: parental PIN gate for delete / pair actions (deferred from v1 design unless it becomes painful in real use)

### Validation

- Run `./gradlew test` (JVM unit tests) — green expected
- Run `./gradlew connectedAndroidTest` against an AVD (Pixel 7 / API 36) — covers Phase 2 Room/DAO instrumented tests, plus any Compose tests added in Phase 5
- Real-device E2E on physical NFC phone with NTAG21x stickers — emulators do not support NFC. Smoke flow: import an mp3 → enter pair mode → tap sticker → return to play screen → tap sticker → audio plays
- Battery soak: leave the phone in always-on mode for ≥ 8 h; confirm wake lock isn't held while idle and that playback survives a screen-off transient

### Push to GitHub

Target: `chopinx/nfc-audio-box` via SSH alias `github.com-personal`.

Commits already authored as `Qinbang Xiao <xiaoqinbang@gmail.com>` (rewritten with `git filter-branch` after the initial work-account slip — backup ref preserved at `refs/original/refs/heads/main` until the push lands cleanly).

```sh
gh repo create chopinx/nfc-audio-box --private --source=. --remote=origin --push
# or, if creating via the web UI:
git remote add origin git@github.com-personal:chopinx/nfc-audio-box.git
git push -u origin main
```

## Known limitations

- Compile/target SDK 36 (Android 16) — bumped from 35 because the local SDK install only had platform 36. Revisit if `androidx` / Compose BOM compatibility shifts on a future bump.
- Min SDK 26 — chosen so `MediaMetadataRetriever` and modern `AudioFocusRequest` APIs work without compatibility shims; pre-API-26 devices are intentionally unsupported.
- Single-locale strings (English). i18n is out of v1 scope.
