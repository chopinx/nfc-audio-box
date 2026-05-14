package com.qinbang.nfcaudiobox.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import androidx.core.content.ContextCompat
import com.qinbang.nfcaudiobox.data.db.AudioFile
import com.qinbang.nfcaudiobox.data.db.Source
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Test

/**
 * Drives [PlaybackController] with a fake bound [PlaybackEngine] and a captured
 * [ServiceConnection], so we can assert command routing and binding behavior without
 * spinning up a real Service.
 */
class PlaybackControllerTest {

    private val audio = AudioFile(
        id = "id-1",
        displayName = "Lullaby",
        storageUri = "file:///audio/id-1.m4a",
        source = Source.IMPORTED,
        durationMs = 1_000L,
        createdAt = 0L,
    )

    @After
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    @Test
    fun play_startsForegroundServiceAndBinds_onFirstCall() {
        val harness = newHarness()

        harness.controller.play(audio)

        // Intent.getComponent() isn't mocked under JVM unit tests — assert on counts +
        // the service flag instead of poking at the captured Intent.
        verify(exactly = 1) { harness.context.startForegroundService(any()) }
        verify(exactly = 1) {
            harness.context.bindService(any<Intent>(), any<ServiceConnection>(), Context.BIND_AUTO_CREATE)
        }
    }

    @Test
    fun play_routesThroughEngine_onceConnected() {
        val harness = newHarness()
        val engine = mockk<PlaybackEngine>(relaxed = true)

        harness.controller.play(audio)
        harness.connection.captured.onServiceConnected(null, mockBinder(engine))

        verify(exactly = 1) { engine.play(audio) }
    }

    @Test
    fun play_secondCall_replacesOnConnectedEngine() {
        val harness = newHarness()
        val engine = mockk<PlaybackEngine>(relaxed = true)

        harness.controller.play(audio)
        harness.connection.captured.onServiceConnected(null, mockBinder(engine))
        val nextAudio = audio.copy(id = "id-2", displayName = "Story")
        harness.controller.play(nextAudio)

        verify(exactly = 1) { engine.play(audio) }
        verify(exactly = 1) { engine.play(nextAudio) }
    }

    @Test
    fun stop_routesThroughEngine_whenConnected() {
        val harness = newHarness()
        val engine = mockk<PlaybackEngine>(relaxed = true)

        harness.controller.play(audio)
        harness.connection.captured.onServiceConnected(null, mockBinder(engine))
        harness.controller.stop()

        verify(exactly = 1) { engine.stop() }
    }

    @Test
    fun stop_doesNothing_whenNeverPlayed() {
        val harness = newHarness()

        harness.controller.stop()

        verify(exactly = 0) { harness.context.startForegroundService(any()) }
        verify(exactly = 0) {
            harness.context.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>())
        }
    }

    @Test
    fun pendingPlay_keepsLatest_untilConnect() {
        val harness = newHarness()
        val engine = mockk<PlaybackEngine>(relaxed = true)

        harness.controller.play(audio)
        val later = audio.copy(id = "id-2")
        harness.controller.play(later)
        harness.connection.captured.onServiceConnected(null, mockBinder(engine))

        verify(exactly = 1) { engine.play(later) }
        verify(exactly = 0) { engine.play(audio) }
    }

    @Test
    fun disconnect_recoversByRebinding_andRoutesNextPlayThroughNewEngine() {
        val harness = newHarness()
        val firstEngine = mockk<PlaybackEngine>(relaxed = true)
        harness.controller.play(audio)
        harness.connection.captured.onServiceConnected(null, mockBinder(firstEngine))

        // Service is killed by memory pressure / crash. Phase 4 (NFC) cannot tolerate
        // silent queueing here — the controller must re-bind on the next play().
        harness.connection.captured.onServiceDisconnected(null)
        val laterAudio = audio.copy(id = "id-2", displayName = "Story")
        harness.controller.play(laterAudio)

        // Two binds: one for the original session, one to recover from disconnect.
        verify(exactly = 2) {
            harness.context.bindService(
                any<Intent>(), any<ServiceConnection>(), Context.BIND_AUTO_CREATE,
            )
        }
        verify(exactly = 2) { harness.context.startForegroundService(any()) }

        // The post-disconnect play() routes through the new engine after reconnect.
        val secondEngine = mockk<PlaybackEngine>(relaxed = true)
        harness.connection.captured.onServiceConnected(null, mockBinder(secondEngine))
        verify(exactly = 1) { secondEngine.play(laterAudio) }
        verify(exactly = 0) { secondEngine.play(audio) }
        // First engine isn't poked after it was lost.
        verify(exactly = 1) { firstEngine.play(audio) }
    }

    // --- Test plumbing ------------------------------------------------------------------

    private class Harness(
        val context: Context,
        val controller: PlaybackController,
        val connection: CapturingSlot<ServiceConnection>,
    )

    private fun newHarness(): Harness {
        val context = mockk<Context>(relaxed = true)
        val connection = slot<ServiceConnection>()
        every { context.startForegroundService(any()) } returns ComponentName("pkg", "svc")
        every {
            context.bindService(any<Intent>(), capture(connection), any<Int>())
        } returns true

        // ContextCompat.startForegroundService delegates to Context.startForegroundService
        // on API 26+; mock the static so our verify() observes the invocation.
        mockkStatic(ContextCompat::class)
        every { ContextCompat.startForegroundService(context, any()) } answers {
            context.startForegroundService(secondArg())
            null
        }

        return Harness(context, PlaybackController(context), connection)
    }

    private fun mockBinder(engine: PlaybackEngine): PlaybackService.LocalBinder =
        mockk<PlaybackService.LocalBinder>().also { every { it.engine } returns engine }
}
