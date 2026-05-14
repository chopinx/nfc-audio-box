# NFC Audio Box — Design

**Date:** 2026-05-14
**Status:** Approved (pending user spec review)
**Author:** Qinbang Xiao

## 1. Goal

A native Android app that turns a phone-in-a-box into a baby/toddler audio toy. The parent imports or records audio files and pairs each one with an NFC tag (sticker, card, or figurine). When the child holds a tagged object near the box, the corresponding audio plays. The phone is permanently mounted in a box, plugged in, and runs the app full-time.

This is a personal project; the target user is the parent who configures it and the child who plays with it.

## 2. Non-goals (v1)

- iOS support
- Multi-device sync or cloud backup
- Streaming services (Spotify, YouTube)
- Multiple user profiles
- Lock-screen / parental-PIN UI (the phone lives inside a box; the child does not touch the screen)
- Play Store distribution

## 3. Key decisions

| Decision | Choice | Rationale |
|---|---|---|
| Platform | Native Android (Kotlin + Jetpack Compose) | First-class access to NFC reader mode, foreground services, wake locks, boot receiver. No cross-platform value for a phone-in-a-box appliance. |
| Audio source | Local files + in-app recording | Fully offline; no accounts, no streaming permissions. |
| NFC identifier | Tag UID only | Works with any NFC tag (including read-only). No NDEF write step at pairing. Mapping lives in app's local DB. |
| Playback semantics | Replace + play once | New tag stops current audio and plays new one to completion. Re-scanning the same tag restarts it. Predictable for a toddler. |
| Audio storage | Copied into app-private storage on import | Mappings survive the parent moving/deleting the original files. Survives reinstall-from-backup later. |
| Always-on strategy | Screen always on, dimmed; foreground service for audio; auto-launch on boot | Required because Android NFC reader mode needs a foreground activity with the screen on. |
| Min SDK | API 26 (Android 8) | Covers ~95% of in-use devices, allows modern APIs. |
| Target SDK | API 36 (Android 16) | Latest stable available on the build host. (Originally specced as API 35; bumped to 36 because that's what the Android Studio installer brought in. No functional impact for v1.) |

## 4. Architecture

Single-activity Jetpack Compose app, organized in feature packages:

```
app/
├── ui/
│   ├── PlayScreen          # full-screen "now playing" — large art, title, waveform
│   └── LibraryScreen       # parent setup: list mappings, import audio, pair tags, record
├── nfc/
│   ├── NfcReaderController # registers ReaderMode in onResume, dispatches tag UID
│   └── PairingController   # one-shot mode: "scan a tag to pair with this audio"
├── audio/
│   ├── PlaybackService     # Foreground Service hosting ExoPlayer; owns audio focus
│   └── PlaybackController  # thin API the UI calls (play(audioFile), stop())
├── recording/
│   └── AudioRecorder       # MediaRecorder wrapper, writes to app-private storage
├── data/
│   ├── db/AppDatabase      # Room
│   ├── db/MappingDao       # CRUD on tag→audio mappings
│   ├── db/AudioFileDao     # CRUD on imported/recorded audio entries
│   └── repo/Repository     # exposes Flows to UI
├── boot/
│   └── BootReceiver        # auto-launch PlayScreen on device boot
└── MainActivity            # hosts NavHost (Play <-> Library)
```

**Module boundaries:**
- `PlaybackService` is a foreground service because Android requires one for any audio that should keep playing reliably and to hold a wake lock without being killed.
- `NfcReaderController` lives at activity scope (NFC reader mode is tied to the foreground activity).
- All screens read the same Room DB through `Repository`, so Library edits propagate to PlayScreen's mapping lookup automatically via `Flow`.
- One activity, two Compose screens, navigated via Compose Navigation.

## 5. Data model

Two Room entities and a foreign-key relationship:

```kotlin
@Entity(tableName = "audio_files")
data class AudioFile(
  @PrimaryKey val id: String,         // UUID
  val displayName: String,            // "Twinkle Twinkle" / "Mama's bedtime story"
  val storageUri: String,             // file:// path in app-private storage
  val source: Source,                 // IMPORTED | RECORDED
  val durationMs: Long,
  val createdAt: Long,
)

@Entity(
  tableName = "tag_mappings",
  foreignKeys = [ForeignKey(
    entity = AudioFile::class,
    parentColumns = ["id"],
    childColumns = ["audioFileId"],
    onDelete = ForeignKey.CASCADE,
  )],
  indices = [Index("audioFileId")],
)
data class TagMapping(
  @PrimaryKey val tagUid: String,     // hex string of NFC UID, lowercased
  val audioFileId: String,
  val label: String?,                 // optional friendly label parent assigns
  val pairedAt: Long,
)

enum class Source { IMPORTED, RECORDED }
```

Audio files are copied into app-private storage (`context.filesDir/audio/<uuid>.<ext>`) on import. The original URI is not retained.

## 6. NFC flow

```
PlayScreen (foreground)
      │
      ▼
NfcAdapter.enableReaderMode(this, callback,
  FLAG_READER_NFC_A | FLAG_READER_NFC_B | FLAG_READER_SKIP_NDEF_CHECK, null)
      │  tag detected
      ▼
callback.onTagDiscovered(tag) → extract tag.id (UID) as lowercase hex
      │
      ▼
Repository.findMappingForUid(uidHex)
      │
 ┌────┴────┐
 │         │
found    not found
 │         │
 ▼         ▼
PlaybackController.play(audioFile)    PlayScreen shows
                                      "Unknown tag — open
                                       Library to pair"
```

**Pairing mode:** when the parent taps "Pair tag" next to an audio file in `LibraryScreen`, the activity flips a flag so the next NFC callback invocation routes to `PairingController` instead of `PlaybackController`. `PairingController` writes the new mapping (upsert by `tagUid`, replacing any existing mapping for that tag) and exits pairing mode.

**Debug helper:** in debug builds, `MainActivity` accepts a deep link `nfcaudio://debug/simulate-tag/<uidHex>` so tag scans can be faked over `adb shell am start -a android.intent.action.VIEW -d "nfcaudio://debug/simulate-tag/04a1b2c3"`.

## 7. Audio playback flow

```
PlayScreen → PlaybackController.play(audioFile)
                 │
                 ▼
        bind/start PlaybackService (foreground, type=mediaPlayback)
                 │
                 ▼
        ExoPlayer.setMediaItem(uri); prepare(); play()
                 │
                 ▼
        Request audio focus (AUDIOFOCUS_GAIN)
                 │
                 ▼
        On completion: stop ExoPlayer, abandon focus,
        service stays alive (idle, ready for next tag)
```

**Replace + play once semantics:** every `play(uri)` call resets the ExoPlayer's media item and starts from position 0. New tag scan during playback resets to the new audio. Same tag re-scanned restarts from 0.

**Audio focus:** standard request/abandon cycle so phone calls and other notifications don't fight the playback. On `AUDIOFOCUS_LOSS_TRANSIENT`, pause; on regain, resume; on permanent loss, stop.

The `PlaybackService` stays running (foreground) for the whole app session so we don't pay startup latency on every tag scan. Notification text reflects current state ("Idle" / "Playing: <title>").

## 8. Always-on behavior

| Concern | Mechanism |
|---|---|
| Audio survives backgrounding & sleep | `PlaybackService` is a `ForegroundService` with `foregroundServiceType="mediaPlayback"` |
| Screen stays on, dimmed | Activity sets `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` and lowers `screenBrightness` to ~0.05 |
| App auto-launches at boot | `BootReceiver` (`RECEIVE_BOOT_COMPLETED`) starts MainActivity with `FLAG_ACTIVITY_NEW_TASK` |
| App not killed by battery optimizer | On first launch, prompt user to grant "Ignore battery optimizations" via `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` intent |
| Lock screen doesn't get in the way | Activity calls `setShowWhenLocked(true)` and `setTurnScreenOn(true)` so PlayScreen shows over the lock screen |

## 9. Permissions

Declared in `AndroidManifest.xml`:

| Permission | Type | Purpose |
|---|---|---|
| `android.permission.NFC` | manifest | Read NFC tags |
| `android.hardware.nfc` (`<uses-feature>`) | manifest | Filter to NFC-capable devices |
| `RECORD_AUDIO` | runtime | Record voice memos |
| `FOREGROUND_SERVICE` | manifest | Run PlaybackService |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | manifest (Android 14+) | Required service type for media playback |
| `POST_NOTIFICATIONS` | runtime (Android 13+) | The foreground service notification |
| `WAKE_LOCK` | manifest | Hold partial wake lock during playback |
| `RECEIVE_BOOT_COMPLETED` | manifest | Auto-launch on boot |

Audio file import uses Storage Access Framework (`ACTION_OPEN_DOCUMENT`); no storage permission required.

## 10. Error handling

| Failure | Behavior |
|---|---|
| Unknown tag scanned | PlayScreen shows a transient banner ("Unknown tag — pair it in Library"). No crash, no audio. |
| Audio file missing on disk (corrupted install) | Playback fails silently; PlayScreen shows "Audio missing" banner; mapping stays so re-import re-links it. |
| ExoPlayer error | Logged + transient banner; service stays alive. |
| Recording fails (mic busy / permission revoked) | Snackbar in LibraryScreen; no DB row written. |
| Boot receiver fires before user has opened app once | No-op (battery-optimization prompt + permissions can't be granted without UI). User opens once manually after install; subsequent boots auto-launch. |

No fallbacks for streaming, no retry loops. This is a single-user offline app; failures are user-facing and recoverable by re-pairing or re-importing.

## 11. Testing strategy

- **Unit tests** (`src/test`, JVM, JUnit5 + MockK)
  - `Repository` mapping lookup
  - `PairingController` state machine
  - NFC UID hex encoding (byte array → lowercase hex string)
- **Room tests** (`src/androidTest`, instrumented)
  - DAO insert/query/delete
  - Foreign-key cascade on AudioFile delete
- **Manual testing** on a physical NFC device
  - Pair tag → scan tag → audio plays
  - Pair same tag to a new audio file → mapping replaced
  - Boot phone → app auto-launches → tag scan still works
  - Audio plays through screen-off lock state with screen kept on
- **Debug deep link** (`nfcaudio://debug/simulate-tag/<uid>`) for repeatable scan testing without physical taps

No CI for v1. Local `./gradlew test connectedAndroidTest` is the loop.

## 12. What's needed to build & run

**Software:**
- Android Studio (latest stable, Koala / Ladybug era)
- JDK 17 (Android Gradle Plugin 8.x)
- Min SDK 26, Target SDK 36
- Libraries: Jetpack Compose, Media3 (ExoPlayer), Room, Hilt (DI), Kotlin Coroutines + Flow

**Hardware:**
- Android phone with NFC (any modern phone; an old retired phone is ideal)
- NFC tags — NTAG213/215 stickers (~€0.20–0.50 each, packs of 50 readily available). UID-only mode means even read-only tags work.
- Physical box / enclosure
- USB charger (phone stays plugged in)

## 13. Repository

- Local: `~/Workspace/local-repos/nfc-audio-box/`
- Remote (created at end of implementation): `git@github.com-personal:chopinx/nfc-audio-box.git`
- Visibility: TBD with user at push time (default suggestion: private)

## 14. Out of scope (deferred)

- Volume control inside the app (use the phone's hardware volume buttons)
- Last-played history / favorites
- Cloud backup of audio library + mappings
- Multiple "playlists" per tag
- iOS port
