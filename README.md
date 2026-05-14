# NFC Audio Box

A native Android app that turns a phone-in-a-box into a baby/toddler audio toy. The parent imports or records audio files and pairs each with an NFC tag (sticker, card, figurine). When the child holds a tagged object near the box, the corresponding audio plays.

## Status

Phase 1 — project scaffold. Empty Compose shell with all permissions declared and DI/DB/audio dependencies wired in build files. No features implemented yet.

See `docs/superpowers/specs/2026-05-14-nfc-audio-box-design.md` for the full design and `docs/superpowers/specs/2026-05-14-nfc-audio-box-phase-plan.md` for the phased rollout.

## Build

Requirements:
- JDK 17
- Android SDK with platform-tools, build-tools, and platform 35 installed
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
| target / compile SDK | 35 (Android 15) |
| Java | 17 |

Library versions are pinned in `gradle/libs.versions.toml`.
