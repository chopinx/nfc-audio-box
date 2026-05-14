# Phase 3 Review — Audio playback (commit `ff4f25c`)

> SHA note: this review was originally written against `6ca49e6`. After dispatch, all 11 commits were author-rewritten (work email → personal email), reshuffling every SHA. The tree, files, message, and diff are byte-identical; only the SHA changed. Rewritten SHA is `ff4f25c`.

**Reviewer:** code-reviewer
**Date:** 2026-05-14
**Verdict:** Approved with one Major to fix before Phase 4 starts driving `play()` from NFC scans (the disconnect-recovery bug becomes unrecoverable in practice without it). All other findings are deferrable.

Scope reviewed against design §7 (Audio playback flow), §8 (Always-on), the Phase 3 deliverables in `docs/superpowers/specs/2026-05-14-nfc-audio-box-phase-plan.md`, and the team-lead's nine focus areas. Read-only review; no edits made.

## Critical
None.

## Major

### MA1. `PlaybackController.bound` is set to `true` on first bind and never reset on disconnect — recovery from `onServiceDisconnected` is impossible
`app/src/main/java/com/qinbang/nfcaudiobox/audio/PlaybackController.kt:30, 41-46, 67-72`

The flow:
- First `play()` calls `ensureStartedAndBound()`, which sets `bound = true` after `bindService` returns.
- `onServiceDisconnected` clears `engine = null` but **does not** reset `bound`.
- Next `play()` short-circuits at `ensureStartedAndBound()` (line 68: `if (bound) return`), sees `engine == null`, stashes into `pendingPlay`, and returns.
- Nothing ever calls `bindService` again, so `onServiceConnected` never fires, and `pendingPlay` sits there forever — every subsequent tag scan silently does nothing.

The implementer's KDoc at `PlaybackController.kt:42-46` correctly notes that disconnects are unexpected for an in-process foreground service, but `onServiceDisconnected` is also delivered when the system kills the service due to memory pressure or when the service crashes / throws in `onCreate`. With Phase 6's "phone-in-a-box, weeks of uptime" goal, "unexpected" eventually happens, and the failure mode is silent (no exception, just dead audio). The unit test at `PlaybackControllerTest.kt:118-130` actually **locks in this broken behavior**: after disconnect, the second play doesn't reach the engine and the test asserts `verify(exactly = 1)`. So the broken state is the documented contract.

Fix is one line: also clear `bound = false` in `onServiceDisconnected`. The next `play()` will re-trigger `ensureStartedAndBound()` and bind a fresh service. The test should also flip — after disconnect+play, the controller should re-bind, not silently queue.

Worth fixing before Phase 4 wires NFC scans to `play()` because once Phase 4 lands, debugging "scan does nothing" through a layer of NFC + service + lookup will be much harder than fixing it now.

## Minor

### MN1. `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` is treated identically to a hard transient loss (full pause)
`app/src/main/java/com/qinbang/nfcaudiobox/audio/PlaybackService.kt:146-150`

```kotlin
AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
    player.playWhenReady = false
    if (wakeLock.isHeld) wakeLock.release()
}
```

`_CAN_DUCK` semantics per the Android docs are "lower volume but keep playing"; the system requested this *because* the other source (e.g. an SMS notification ding) is willing to share. Pausing is a valid choice for a kids' toy that "shouldn't compete," but it diverges from what `_CAN_DUCK` means and from the implementer's own docstring at lines 36-37 which only mentions transient loss. Either:
- Genuinely duck (e.g. `player.volume = 0.2f` on the duck branch, restore on `AUDIOFOCUS_GAIN`), or
- Comment the deliberate decision: "We pause on duck too because mid-story half-volume is more distracting for a toddler than a brief pause."

Not blocking. Calling out so the choice is conscious.

### MN2. Wake lock + notification stay "Playing" through transient focus loss
`PlaybackService.kt:146-150`

On transient loss the code pauses ExoPlayer and releases the wake lock, but doesn't call `updateNotification(playing = false)`. The notification continues to read "Playing: <title>" while audio is silent. Design §7 says "Notification text reflects current state" — at the very least, this is a semantic mismatch.

Decision-dependent: if MN1 is resolved by genuinely ducking, this isn't an issue. If you keep the "pause on duck" behavior, update the notification to "Paused: <title>" or "Idle" so the parent looking at the notification shade gets accurate state.

### MN3. `pendingPlay` doc comment in `stop()` contradicts the code
`PlaybackController.kt:59-65`
```kotlin
fun stop() {
    engine?.stop()
    // Don't drop the pending request — if play arrived first and we're still binding,
    // honor it. A user-initiated stop while still binding is vanishingly rare; just
    // forget the queued play in that case.
    pendingPlay = null
}
```
The comment first says "don't drop the pending request" then says "just forget the queued play." The code drops it. The intended behavior (drop on stop) is the right one for an NFC toy — if the parent stops, they want it stopped, not eventually-played. Fix is to delete the contradictory first sentence so the comment matches the code.

### MN4. `PlaybackController` and the cached `engine` are not thread-safe
`PlaybackController.kt:28-30`

`engine`, `pendingPlay`, and `bound` are mutated from at least two threads:
- `play()` / `stop()` from the caller (UI / NFC, expected main thread)
- `onServiceConnected` / `onServiceDisconnected` from the system, **on the main thread by default** (no Handler passed to `bindService`).

So in practice today everything runs on main and is fine. But Phase 4's NFC scan callbacks fire from `enableReaderMode`'s callback thread (a binder thread by default — see design §6) and design §6 doesn't mention dispatching back to main before calling Repository / `PlaybackController`. If Phase 4 invokes `PlaybackController.play()` directly from the NFC callback, you'll get concurrent reads/writes on `engine` and `pendingPlay` with no `@Volatile` or lock.

Cheapest fix: `@Volatile` on the three vars, plus a small `synchronized(connection)` block around the read-then-act pair in `play()` / `stop()` / `ensureStartedAndBound`. Better: have `PlaybackController` post all work to a main-thread Handler so the contract is "always main thread", and document it. Phase-4-blocking only if NFC plumbing decides to call straight from the binder callback.

### MN5. `ContextCompat.startForegroundService` is unnecessary at min SDK 26
`PlaybackController.kt:8, 70`

App `minSdk = 26`; `Context.startForegroundService` was added in API 26. `ContextCompat.startForegroundService` only exists to bridge older APIs and adds no value here. Replacing with `context.startForegroundService(intent)` removes one import and matches the actual support range. Pure tidiness; not blocking.

### MN6. `WAKE_LOCK_TIMEOUT_MS = 1h` is fine, but the per-`play()` wake-lock acquire pattern can leave a stale 1h timer running across multiple plays
`PlaybackService.kt:105`
```kotlin
if (!wakeLock.isHeld) wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
```
On the second `play()`, the wake lock is still held from the first play (we haven't called `release()` between sequential plays — only on stop/completion/error/transient-loss). The `if (!wakeLock.isHeld)` guard skips the re-acquire, so the timeout from the *first* `play()` continues to count down. Across, say, ten plays in 10 minutes, the lock will be released by the timeout 50 minutes after play #1 even though play #10 is still running. Worst case for a 1h cap is "lock drops 1h after the first play of the session, then plays continue without holding the wake lock" — the audio still plays (ExoPlayer doesn't need the wake lock; the service notification keeps the process alive), but you lose the documented "stay awake during playback" guarantee for plays past the timeout window.

Two cheap fixes: (a) `release()` then re-`acquire(timeout)` at the top of `play()`, refreshing the timer; or (b) drop the explicit timeout (`acquire()` with no arg) and rely on the explicit `release()` calls — the timeout was described as a safety net, not a budget. Either is fine. Not blocking; for a single-user toy a stuck wake lock isn't a battery emergency.

## Nits

### N1. `MainActivity` PendingIntent has no `FLAG_ACTIVITY_NEW_TASK` and no `Intent.action`
`PlaybackService.kt:224-229`

For a launcher-style click intent, Android usually wants `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP` (or set `Intent.FLAG_ACTIVITY_SINGLE_TOP` with `singleTask` launch mode in the manifest, which IS already set on `MainActivity`). The current code will work because `MainActivity` has `launchMode="singleTask"`, so the intent will land on the existing task. Calling out as a "won't bite today, might bite if launch mode ever changes."

### N2. `ExoPlayer.Builder(this).build()` doesn't pass `AudioAttributes` to the player
`PlaybackService.kt:70`

The audio focus request has the right `AudioAttributes` (`USAGE_MEDIA` / `CONTENT_TYPE_MUSIC`), but the ExoPlayer instance itself defaults to `USAGE_MEDIA` / `CONTENT_TYPE_UNKNOWN`. Using `.setAudioAttributes(attributes, /* handleAudioFocus = */ false)` on the builder makes the routing decisions (e.g. ducking with the system, headset jack behavior) consistent with the focus request. We pass `handleAudioFocus = false` because we manage focus ourselves. Cosmetic but cheap.

### N3. `currentTitle` is set in `play()` before `requestAudioFocus()` is checked — wait, actually `requestAudioFocus()` is checked first
`PlaybackService.kt:97-100`

I initially thought the title was set even when focus was denied. Reread — `if (!requestAudioFocus()) return` is at the top, then `currentTitle = audioFile.displayName`. ✓ No bug, just confirmed.

### N4. No metric / log on focus-request denial
`PlaybackService.kt:171-176`

`requestAudioFocus` returning false silently no-ops the entire `play()` call. The user will see "I scanned a tag and nothing happened" with no UI signal. Out of scope (Phase 5 owns the UI banner) but worth a `Log.w` so adb-debugging the box is possible.

### N5. `setReferenceCounted(false)` is correct because we manage acquire/release in pairs, not nested — but it would be worth a one-line comment so nobody adds a nested acquire pattern later
`PlaybackService.kt:64-66`. Minor.

### N6. `PlaybackEngine` interface is the right seam
`PlaybackEngine.kt`

Two methods, both already on the public Service surface, exposing exactly what the controller needs and nothing more. Tests confirm it does the job. Approved.

### N7. `playerListener` removal in `onDestroy`
`PlaybackService.kt:90-91`

`removeListener` then `release` — correct. ExoPlayer.release() also clears listeners internally, so the explicit removal is belt-and-suspenders. Fine.

## Approved-with-changes-or-blocking

**Approved.** Single Major (MA1, disconnect-recovery) is worth folding in now while the controller is fresh in everyone's head — the unit test at `PlaybackControllerTest.kt:118-130` should flip from "post-disconnect play queues silently" to "post-disconnect play re-binds and re-plays." MN4 (thread-safety) is the next thing I'd want fixed, but it's only a real bug if Phase 4 calls into `PlaybackController` from the NFC callback thread without dispatching to main first — flag it to the Phase 4 implementer.

### Item-by-item check against the nine focus areas

1. **Foreground service correctness** — `startForegroundIdle()` called from `onCreate` (`PlaybackService.kt:75`), so the 5-second deadline is satisfied even if the very first inbound is `bindService` with `BIND_AUTO_CREATE` (no `startForegroundService` first). Manifest `<service>` declares `foregroundServiceType="mediaPlayback"` matching the `FOREGROUND_SERVICE_MEDIA_PLAYBACK` permission, and the runtime call uses `ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` on Android Q+ ✅. Channel created on `Build.VERSION.SDK_INT >= O` with idempotent guard ✅.
2. **Audio focus state machine** — `AUDIOFOCUS_GAIN` requested per `play()` ✅; `AudioAttributes USAGE_MEDIA`/`CONTENT_TYPE_MUSIC` ✅; `AUDIOFOCUS_LOSS_TRANSIENT` pauses + preserves position (`playWhenReady=false` keeps current position) ✅; `_CAN_DUCK` handled — see MN1; `AUDIOFOCUS_LOSS` stops + abandons ✅; `AUDIOFOCUS_GAIN` resumes if media item still loaded ✅.
3. **Wake lock lifecycle** — Acquired only when actually playing (`play()` and `AUDIOFOCUS_GAIN` resume); released on `stop()`, `STATE_ENDED`, `onPlayerError`, transient focus loss, and `onDestroy` ✅. See MN6 for the timeout-across-plays edge.
4. **ExoPlayer lifecycle** — Single instance (`PlaybackService.kt:48, 70`), released in `onDestroy` (`PlaybackService.kt:91`), listener removed before release (`PlaybackService.kt:90`) ✅.
5. **Replace+play-once** — `play()` does `setMediaItem` + `prepare()` + `playWhenReady=true` (`PlaybackService.kt:101-103`). `setMediaItem` (single-arg form) defaults to position 0 ✅.
6. **Threading** — All ExoPlayer / AudioManager / Notification calls happen on main: Service callbacks are on main, `OnAudioFocusChangeListener` defaults to main when no Handler is passed to the `AudioFocusRequest.Builder`, ExoPlayer Player.Listener fires on the application looper. ✅ for Phase 3 in isolation. Phase 4 caveat in MN4.
7. **PlaybackController binding semantics** — First `play()` calls `startForegroundService` then `bindService` (`PlaybackController.kt:69-71`). Pre-connection plays land in single-slot `pendingPlay` and the latest wins (the test at `PlaybackControllerTest.kt:104-116` confirms). `stop()` between bind request and `onServiceConnected` no-ops engine and clears `pendingPlay` (`PlaybackController.kt:59-65`) — verified, no race. The bigger problem is post-disconnect — see MA1.
8. **PlaybackEngine interface** — Right seam. Two methods, no leakage. Approved (N6).
9. **Notification** — Content text changes via `updateNotification(playing)` driven by play/stop/end/error/idle (`PlaybackService.kt:106, 115, 126, 135, 202`); see MN2 for the transient-loss gap. Click intent targets `MainActivity` by component (explicit, not implicit) with `FLAG_IMMUTABLE` ✅, no Android 31+ implicit-PendingIntent trap.
