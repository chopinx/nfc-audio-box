# NFC Audio Box

A native Android app that turns a phone-in-a-box into a baby/toddler audio toy. The parent imports or records audio files and pairs each with an NFC tag (sticker, card, figurine). When the child holds a tagged object near the box, the corresponding audio plays.

## Status

**Phases 1–3 complete.** The data layer persists `AudioFile` and `TagMapping` rows with file-on-disk lifecycle pinned to DB rows; the foreground playback service handles audio focus, wake lock, and notification state for `IDLE` / `PLAYING` / `PAUSED`.

**Phases 4–6 remaining** (NFC reader, recording, UI, always-on, real-device E2E). See [`docs/STATUS.md`](docs/STATUS.md) for the detailed remaining-work plan.

For the original scope, see `docs/superpowers/specs/2026-05-14-nfc-audio-box-design.md` (design) and `docs/superpowers/specs/2026-05-14-nfc-audio-box-phase-plan.md` (phase rollout).

## Build

Requirements:
- JDK 17
- Android SDK with platform-tools, build-tools, and platform 36 installed
- Set `ANDROID_HOME` (or create `local.properties` with `sdk.dir=/path/to/Android/sdk`)

```sh
./gradlew assembleDebug
```

The wrapper downloads Gradle 8.10.2 on first run.

## Project layout

```
app/
  build.gradle.kts                Module build script
  src/main/
    AndroidManifest.xml           Permissions and entry points
    java/com/qinbang/nfcaudiobox/
      NfcAudioApp.kt              @HiltAndroidApp Application
      MainActivity.kt             Single activity, hosts Compose UI
      ui/theme/Theme.kt           Material3 theme wrapper
    res/                          Resources (strings, colors, launcher)
gradle/
  libs.versions.toml              Centralised dependency versions
  wrapper/                        Gradle wrapper
build.gradle.kts                  Root build script
settings.gradle.kts               Module + repository configuration
gradle.properties                 JVM args, AndroidX flags
```

## Versions

| Component | Version |
|---|---|
| Android Gradle Plugin | 8.7.3 |
| Kotlin | 2.0.21 |
| Gradle | 8.10.2 |
| min SDK | 26 (Android 8.0) |
| target / compile SDK | 36 (Android 16) |
| Java | 17 |

Library versions are pinned in `gradle/libs.versions.toml`.
