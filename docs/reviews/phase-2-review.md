# Phase 2 Review — Data layer (commit `1fecbdf`)

**Reviewer:** code-reviewer
**Date:** 2026-05-14
**Verdict:** Approved with minor changes (one Major finding worth folding in before Phase 3 lands write paths through Repository).

Scope reviewed against design §5, the Phase 2 deliverables in `docs/superpowers/specs/2026-05-14-nfc-audio-box-phase-plan.md`, and the implementer's six handoff items. Read-only review; no edits made.

## Critical
None.

## Major

### MA1. `AudioFileDao.insert` uses `OnConflictStrategy.REPLACE` — collides with `tag_mappings` `ON DELETE CASCADE` to silently nuke mappings
`app/src/main/java/com/qinbang/nfcaudiobox/data/db/AudioFileDao.kt:23-24`
```kotlin
@Insert(onConflict = OnConflictStrategy.REPLACE)
suspend fun insert(audioFile: AudioFile)
```
SQLite's `REPLACE` resolution does a **DELETE then INSERT** of the conflicting row. Because `tag_mappings.audioFileId` is `ON DELETE CASCADE`, any insert that collides on `AudioFile.id` will silently delete every TagMapping that referenced the prior row before re-inserting the new AudioFile. Today this is gated by UUID generation in `AudioStorage.import` (`AudioStorage.kt:43`) so collisions are effectively impossible — but:
- The DAO contract advertises a write that destroys mappings as a side effect, with no comment warning callers.
- Any future "re-import same file" flow, or "mutate AudioFile via insert() rather than update()" — both very natural — will trigger the trap.
- It's inconsistent with the design intent: re-pairing tags is meant to be the only "replace" semantic (and that's correctly modeled on `MappingDao.upsert`). AudioFile rows shouldn't be silently swappable.

Recommended: switch to `OnConflictStrategy.ABORT` (Room's default) and rely on the existing `@Update` for mutations. If you ever need an upsert for AudioFile, add an explicit `upsert(...)` method with a comment about the cascade implication, rather than letting `insert` carry that meaning. Worth fixing before Phase 3 builds the SAF import → recording flow that calls these mutators in earnest.

## Minor

### MN1. `AudioStorage.import` leaks a partial file on disk if `copyTo`, `probeDurationMs`, or `dao.insert` throws after the target file is created
`app/src/main/java/com/qinbang/nfcaudiobox/data/storage/AudioStorage.kt:39-61`

The flow:
1. `target = File(audioDir, "$id.$extension")` — path computed
2. `resolver.openInputStream(...).use { input -> target.outputStream().use { output -> input.copyTo(output) } }` — partial write on `IOException`
3. `probeDurationMs(target)` — currently swallows errors, but
4. `audioFileDao.insert(entity)` — can fail (DB closed, disk full, etc.)

If steps 2 or 4 throw, `target` is left orphan on disk with no DB row pointing at it (the very orphan the implementer's design comment warns against). Wrap the post-create work in a `try { ... } catch (t: Throwable) { target.delete(); throw t }` so the on-disk side rolls back when the DB side fails. The description on `AudioStorage` (`AudioStorage.kt:22-27`) is exactly the contract that this gap violates.

### MN2. `AudioStorage.delete` ignores file-delete failure
`AudioStorage.kt:64-67`
```kotlin
suspend fun delete(audioFile: AudioFile) = withContext(Dispatchers.IO) {
    Uri.parse(audioFile.storageUri).path?.let { File(it).delete() }
    audioFileDao.delete(audioFile)
}
```
`File.delete()` returns `false` on failure (locked file, permission, gone) and there is no log/throw. The DB row is then deleted regardless, so the user sees the file vanish in UI but bytes may remain on disk. Acceptable behavior is debatable, but at minimum a `Log.w(...)` would help the parent's "where did my recording go" debugging. Not blocking.

### MN3. Repository leaks Room entity types (`AudioFile`, `TagMapping`) directly to consumers
`app/src/main/java/com/qinbang/nfcaudiobox/data/repo/Repository.kt:23-40`
Phase 2's brief and the implementer's handoff describe the boundary as "UI never touches DAOs directly" — and that boundary is enforced (UI will get DAOs only via Repository / AudioStorage). However Repository's return types are the Room entities themselves (`AudioFile`, `TagMapping`), so any future schema change ripples into all UI screens. For a small single-user app this is fine, and the alternative (separate UI models + mappers) is over-engineering for now. Calling out so it's a conscious choice rather than an accident — recommend leaving as-is for Phase 3/4 and revisiting only if a screen needs a denormalized projection (e.g. "AudioFile + its mappings count").

### MN4. `Repository.@Singleton` is unnecessary
`Repository.kt:17-21`
The class holds two injected DAO references and no mutable state. `@Singleton` is harmless but misleading — readers may think there's a reason it must be a singleton. `@Reusable` or unscoped would be more honest. Nit-adjacent. Not blocking.

### MN5. No test for `AudioStorage` despite it being the most failure-prone component
The brief listed: "Unit tests: hex encoding, repository wiring" + "Instrumented tests: DAO insert/query/delete, FK cascade" — and all four shipped. So this is technically deliverable-complete. But `AudioStorage.import` is the only code in this commit that touches the filesystem, ContentResolver, and MediaMetadataRetriever — three real-world things to get wrong — and ships with no test coverage. An instrumented round-trip (write a small WAV to a fake content URI via `FileProvider`, import it, assert row exists + bytes match + duration > 0) would catch MN1 / MN2 regressions cheaply.

### MN6. `AppDatabase` has no migration test wiring even though `exportSchema = true` and the androidTest assets are pre-wired
`AppDatabase.kt:6-10`, `app/build.gradle.kts:28-30`

The `MigrationTestHelper` plumbing is half-built: `room.schemaLocation` is set, the schemas dir is added to androidTest assets, and `androidx.room:room-testing` is on the classpath (`libs.versions.toml` + `app/build.gradle.kts:100`). The first migration won't land until at least Phase 3 or beyond, so leaving the helper for "first time we bump the schema version" is reasonable. Calling it out so it doesn't get forgotten.

## Nits

### N1. `MappingDao` exposes both `delete(mapping)` and `deleteByUid(uid)` but Repository only exposes the second clearly while wrapping the first — the surface is slightly redundant
`MappingDao.kt:26-30`, `Repository.kt:38-40`

If callers only ever know the UID at delete time (which is the design — tags are looked up by UID, mappings keyed by UID), `delete(mapping)` adds no value over `deleteByUid`. Drop one or document the asymmetry. Not blocking.

### N2. `AppDatabase` doesn't register the `Source` enum converter — Room handles enums via reflection but this is fragile for ProGuard later
`AppDatabase.kt`, `Source.kt`

Room serializes enum-typed columns by name when no `@TypeConverter` is registered — works fine here. When R8/minify is turned on (Phase 1 review's M3), the enum constant names need to be kept. Either add `-keepnames enum com.qinbang.nfcaudiobox.data.db.Source { *; }` to `proguard-rules.pro` ahead of time, or add an explicit `@TypeConverter` for `Source` so the column stores an int and the enum class can be obfuscated freely. Not Phase-2-blocking but worth doing the next time `proguard-rules.pro` gets touched.

### N3. `RepositoryTest` is purely "delegates to DAO" wiring tests — borderline mocks-of-mocks
`app/src/test/java/com/qinbang/nfcaudiobox/data/repo/RepositoryTest.kt`

Each test mocks the DAO's return, calls Repository, and asserts the value is passed through. There's no real logic in Repository to test (it is a pass-through), so this is genuinely all there is to assert. The tests do guard against accidental rewrites (e.g. someone "clever" decoding the UID before forwarding) which is a real value, just a small one. Acceptable. Not all wiring tests are bad — these are short, readable, and lock the surface.

### N4. `AudioStorage.probeDurationMs` returns `0L` for both "could not probe" and "0-length file"
`AudioStorage.kt:84-89`

Indistinguishable from the caller's perspective; the UI in Phase 5 will treat both as "unknown duration". Acceptable for a kids' toy. Worth a one-line comment.

### N5. `AudioStorage` uses the deprecated `Uri.parse(...).path` round-trip rather than `audioFile.storageUri.toUri().toFile()`
`AudioStorage.kt:65`

Functionally identical for `file://` URIs but `androidx.core.net.toFile()` (already implicitly available since `core-ktx` is on the classpath) is the documented form and surfaces non-`file:` schemes via `IllegalArgumentException` rather than silently no-op'ing. Tiny.

### N6. `MediaMetadataRetriever.use` is a private inline extension shadowing the same-name `kotlin.AutoCloseable.use`
`AudioStorage.kt:91-92`

This is correct and necessary (`MediaMetadataRetriever` is API-29+ `AutoCloseable`, app min is 26). Just worth a one-line comment so a future reader doesn't "fix" it by deleting the redundant-looking helper. The implementer's handoff message captures the why; the code itself doesn't.

### N7. `MappingDaoTest.deletingAudioFile_cascadesToMappings` doesn't assert PRAGMA foreign_keys is on
`app/src/androidTest/java/com/qinbang/nfcaudiobox/data/db/MappingDaoTest.kt:88-99`

Room enables `PRAGMA foreign_keys=ON` by default in `RoomOpenHelper`, so this test does what it claims to do. But this is the kind of thing that quietly breaks if someone later swaps in a custom `OpenHelperFactory`. Could pre-empt with an `assertTrue(db.openHelper.writableDatabase.isDatabaseIntegrityOk)` — or just trust Room. I'd trust Room.

### N8. `gradle/libs.versions.toml` declares `androidx-room-testing` but not the AndroidX SQLite runtime — Room pulls it transitively today, but lock it explicitly when the version conflict bites
Not actionable now.

## Approved-with-changes-or-blocking

**Approved.** No critical findings; one Major (MA1, the `REPLACE` cascade hazard) that's worth a one-line fix before Phase 3 starts wiring the import/record paths in earnest. MN1 (partial-file orphan on import failure) is the next priority — it directly contradicts AudioStorage's own KDoc contract.

### Item-by-item check against Phase 2 review focus areas

1. **Room entity correctness vs design §5** — Both entities match the spec exactly: `AudioFile` PK + 5 columns ✅; `TagMapping` PK on `tagUid` ✅, FK to `AudioFile.id` with `CASCADE` ✅, `Index("audioFileId")` ✅, nullable `label` ✅. Table names `audio_files` / `tag_mappings` match. `Source` enum two values match.
2. **DAO correctness** — Reads return `Flow` (`observeAll`, `observeById`, `findMappingForUid`, `observeMappingsForAudio`) ✅. Writes are `suspend` ✅. No LiveData ✅. `findById` is `suspend` (one-shot read) ✅. `findMappingForUid` is `Flow` (design §6 requires reactive lookup) ✅. `MappingDao.upsert` uses REPLACE for re-pairing semantics ✅. `AudioFileDao.insert` is REPLACE — see MA1.
3. **Repository encapsulation** — DAO surface not leaked ✅; entity types leaked (MN3, accepted).
4. **AudioStorage failure handling** — Partial-file leak on import failure (MN1). Silent file-delete failure (MN2). `MediaMetadataRetriever` uses correctly handles API 26 (private inline `use`) ✅.
5. **Backup rules** — `backup_rules.xml` (`<full-backup-content>`) excludes `nfc_audio_box.db` + `-shm` + `-wal` and `audio/` ✅. `data_extraction_rules.xml` mirrors for both `cloud-backup` and `device-transfer` ✅. Wired in manifest at `AndroidManifest.xml:19-20` ✅. Design §2 cloud-backup exclusion satisfied.
6. **Hilt scoping** — `AppDatabase` `@Singleton` ✅. DAOs unscoped — but they come from a `@Singleton` `AppDatabase` and `roomDatabase.audioFileDao()` returns the same DAO instance per call by Room's contract, so they are effectively singletons even without the annotation. Correct (and Repository / AudioStorage will see consistent DAO instances). `Repository` `@Singleton` (MN4 — unnecessary but harmless). `AudioStorage` `@Singleton` ✅ (it caches `audioDir` lazily).
7. **Test quality** — Cascade test is convincing (`MappingDaoTest:88`). DAO tests use real in-memory Room ✅. Repository tests are wiring-only (N3 — accepted). UidHex tests cover empty, zero, 0xFF, multi-byte order, sign-extension, lowercase invariant — solid. Missing: AudioStorage round-trip test (MN5).

### Implementer's six handoff items, addressed

1. **AudioStorage owns insert/delete, not Repository** — Boundary clean. Comment in `Repository.kt:14-15` explicitly points readers at `AudioStorage` for the lifecycle. UI will be tempted to bypass only if it acquires `AudioFileDao` directly via Hilt, which Hilt allows (DAOs are `@Provides` in `DatabaseModule`). Consider tightening by removing the `@Provides AudioFileDao` from public Hilt graph and having `AudioStorage` / `Repository` consume `AppDatabase` directly — but that's a Phase-3-or-later cleanup, not Phase-2-blocking.
2. **`UidHex.kt` shipped now** — Fine. Tested. 5 lines. No reason to defer.
3. **JUnit4 vs JUnit5** — Stay JUnit4. AndroidJUnit4 runner is JUnit4-based; JUnit5 requires the (unofficial) Jupiter-Android plugin and is awkward for instrumented tests. No reason to switch.
4. **`exportSchema=true` + `room.schemaLocation` KSP arg** — Wired correctly at `app/build.gradle.kts:24-26` and the schemas dir is registered as androidTest assets at `:28-30`. First Room build will populate `app/schemas/com.qinbang.nfcaudiobox.data.db.AppDatabase/1.json`. Make sure that gets committed to git when the SDK first runs locally — the absence today is fine, but Phase 3 should not let a bumped schema version slip through without checking in the v2 JSON next to the v1 JSON.
5. **`MediaMetadataRetriever.use` custom inline** — Correct call. See N6 about adding a comment.
6. **`OnConflictStrategy.REPLACE` on `tag_mappings`** — Correct for re-pairing semantics, and the `MappingDaoTest.upsert_replacesExistingMappingForSameUid` test locks it. Note that on a child-table `REPLACE`, `ON DELETE CASCADE` does NOT fire (the row being deleted is the conflicting child, not the parent). So this is safe — unlike MA1 on the parent table.
