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
 * the request in [pendingPlay] and it fires from [ServiceConnection.onServiceConnected].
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
            // Process death of the service is unexpected for an in-process foreground
            // service, but if it happens we drop the cached engine so the next play()
            // re-binds.
            engine = null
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
        // Don't drop the pending request — if play arrived first and we're still binding,
        // honor it. A user-initiated stop while still binding is vanishingly rare; just
        // forget the queued play in that case.
        pendingPlay = null
    }

    private fun ensureStartedAndBound() {
        if (bound) return
        val intent = Intent(context, PlaybackService::class.java)
        ContextCompat.startForegroundService(context, intent)
        bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }
}
