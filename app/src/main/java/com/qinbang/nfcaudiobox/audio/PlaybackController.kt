package com.qinbang.nfcaudiobox.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.qinbang.nfcaudiobox.data.db.AudioFile
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Public API the UI calls to drive playback. Replace-and-play-once: every [play] cancels any
 * current playback and starts the new file from position 0.
 *
 * Owns the binding lifecycle. The first [play] triggers `startForegroundService` + `bindService`;
 * after that the service stays foreground for the whole app session and we just route commands
 * through the cached [PlaybackEngine]. If a [play] arrives before the binder is ready, we stash
 * the request in [pendingPlay] and it fires from [ServiceConnection.onServiceConnected]. After
 * a service disconnect (memory pressure / process kill) the next [play] re-binds.
 *
 * **Threading contract:** all public methods must be invoked from the main thread. The
 * `ServiceConnection` callbacks are also delivered on main (no Handler is passed to
 * [Context.bindService]), so the mutable state ([engine], [pendingPlay], [bound]) is
 * single-threaded by construction. Phase 4's NFC reader-mode callback fires on a binder
 * thread — its caller is responsible for dispatching back to main before invoking [play].
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private var engine: PlaybackEngine? = null
    private var pendingPlay: AudioFile? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            engine = (binder as? PlaybackService.LocalBinder)?.engine
            pendingPlay?.let {
                pendingPlay = null
                engine?.play(it)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // Service is gone (memory-pressure kill / crash). Drop both the cached
            // engine *and* the bound flag so the next play() re-binds — otherwise
            // ensureStartedAndBound would short-circuit forever and every subsequent
            // tag scan would silently queue into pendingPlay with no rebind ever.
            engine = null
            bound = false
        }
    }

    fun play(audioFile: AudioFile) {
        ensureStartedAndBound()
        val current = engine
        if (current != null) {
            current.play(audioFile)
        } else {
            pendingPlay = audioFile
        }
    }

    fun stop() {
        engine?.stop()
        // Drop the pending request too: if the parent stops, they want it stopped, not
        // eventually-played once binding completes.
        pendingPlay = null
    }

    private fun ensureStartedAndBound() {
        if (bound) return
        val intent = Intent(context, PlaybackService::class.java)
        ContextCompat.startForegroundService(context, intent)
        bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }
}
