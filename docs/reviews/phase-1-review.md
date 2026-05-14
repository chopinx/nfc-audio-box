# Phase 1 Review — Project scaffold (commit `123299e`)

**Reviewer:** code-reviewer
**Date:** 2026-05-14
**Verdict:** Approved with minor changes (none blocking).

Scope reviewed against design §9 permissions and the Phase 1 deliverables in `docs/superpowers/specs/2026-05-14-nfc-audio-box-phase-plan.md`. Read-only review; no edits made.

## Critical
None.

## Major
None.

## Minor

### M1. `themes.xml` parents the framework `android:Theme.Material.NoActionBar`, not a Material3 / `Theme.AppCompat` family
`app/src/main/res/values/themes.xml:3`
```
<style name="Theme.NfcAudioBox" parent="android:Theme.Material.NoActionBar" />
```
The Compose UI itself is fine because `NfcAudioBoxTheme` (`Theme.kt:13`) wraps content in `MaterialTheme`, but the Activity-level XML theme is what controls the system bars, splash background, and any non-Compose surfaces. The framework `android:Theme.Material` is the pre-AppCompat Holo-era Material theme — it works on min SDK 26, but the modern norm for a Compose app is a `Theme.Material3.*` (or `Theme.MaterialComponents.*`) parent so status bar / nav bar tinting and the SplashScreen API behave as expected. Phase 6 will turn screen-on / lock-screen flags on; getting the parent theme right now avoids surprise white flashes or contrast issues then.

Suggested: parent on something like `android:Theme.Material.Light.NoActionBar` is *worse* (light), not better; better is to depend on `androidx.appcompat` or `com.google.android.material` and use `Theme.Material3.DayNight.NoActionBar`. This is a trivial follow-up but is technically a deliverable miss for "Material3 dark theme" (Phase 5/6).

### M2. `MainActivity` declares `android:theme="@style/Theme.NfcAudioBox"` redundantly
`AndroidManifest.xml:29` repeats the application theme on the activity. Harmless, but noise; remove from the activity unless intentionally diverging later.

### M3. `release` build type has `isMinifyEnabled = false`
`app/build.gradle.kts:31-36` ships release without R8/minification. Defensible for a single-user sideloaded app, but the `proguardFiles(...)` line is then dead config. Either flip minify on (recommended once Hilt + Room codegen settles) or drop the `proguardFiles` block until you do. Not Phase-1-blocking.

### M4. `gradle.properties` is missing `kotlin.daemon.jvmargs` and the AGP "non-final R class" pair is incomplete
You set `android.nonTransitiveRClass=true` (good) but not `android.nonFinalResIds=true`. Minor; tighten when convenient.

## Nits

### N1. `app/src/main/res/xml/` exists but is empty
Empty dir, untracked by git anyway. Either populate (e.g. a `data_extraction_rules.xml` / `backup_rules.xml` since `android:allowBackup="true"`) or remove. Adding the backup rules is worth doing before Phase 2 lands real user data — `allowBackup="true"` with no rules file means Room DB and recorded audio will sync to Google's auto-backup by default, which probably isn't what you want for a kids' toy.

### N2. `colors.xml` defines only `black`/`white` and is referenced by `ic_launcher.xml`
Fine for a placeholder launcher icon; flagged only because the design spec mentions a low-light / warm palette for Phase 5/6. Out of scope here.

### N3. README "Project layout" section omits the `data/`, `audio/`, `nfc/`, `recording/`, `boot/` directories
That's accurate today (they don't exist yet) but worth a one-line note that they'll appear in Phases 2–6, so a fresh contributor doesn't think the layout is final.

### N4. Commit message says "Build verified up to the point of Android SDK resolution"
Worth promoting to the PR description / Phase-2 prereq checklist that the host is missing the Android SDK so `assembleDebug` is unverified end-to-end. Already flagged to team-lead per task brief — recording it here for traceability.

### N5. `kotlinx-coroutines-test` is declared in `libs.versions.toml` and `app/build.gradle.kts:91` but is unused this phase
Expected — Phase 2 starts using it. Acceptable; just calling out that the unused-deps lint will flag it if you wire one up later.

## Approved-with-changes-or-blocking

**Approved.** No critical or major issues. Phase 1's done-when criteria ("`./gradlew assembleDebug` succeeds and the APK installs and shows a blank screen") cannot be exercised on this host (no Android SDK), but the code as committed is consistent with that target. The minor items (especially M1 theme parent and N1 backup rules) are worth folding into Phase 2 or a small follow-up commit before user data lands; none blocks Phase 2 from starting.

### Item-by-item check against Phase 1 review focus areas

1. **Permissions correctness** — All 7 declared, levels match design §9, `<uses-feature android:name="android.hardware.nfc" required="true">` present. `AndroidManifest.xml:4-14` ✅
2. **Gradle / version-catalog hygiene** — AGP 8.7.3 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28 are aligned (KSP version must match Kotlin); Compose plugin (`org.jetbrains.kotlin.plugin.compose`) is the correct Kotlin-2.x form (no `composeOptions { kotlinCompilerExtensionVersion }` needed). Compose BOM 2024.12.01, Hilt 2.52, Room 2.6.1, Media3 1.5.1 all current and mutually compatible. ✅
3. **Hilt setup** — `NfcAudioApp` `@HiltAndroidApp` (`NfcAudioApp.kt:6`), `MainActivity` `@AndroidEntryPoint` (`MainActivity.kt:16`), `android:name=".NfcAudioApp"` wired in manifest (`AndroidManifest.xml:17`). ✅
4. **Security antipatterns** — Only `MainActivity` is exported and it has a launcher intent filter; no `android:debuggable="true"`; no hardcoded secrets; `applicationId="com.qinbang.nfcaudiobox"` matches `namespace`. Debug build appends `.debug` suffix — good for parallel install. ✅
5. **SDK config** — `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`. Matches plan. ✅
6. **Project hygiene** — `.gitignore` covers `.gradle/`, `build/`, `local.properties`, `.idea/`, `*.iml`, keystores, OS/log files, and explicitly un-ignores the wrapper jar. Wrapper points at `gradle-8.10.2-bin.zip` from `services.gradle.org` with `validateDistributionUrl=true` — checksum sanity OK. ✅
7. **What's missing that shouldn't be missing** — Backup rules (N1) are the only thing I'd want before Phase 2 ships real user data; still not Phase-1-blocking.
