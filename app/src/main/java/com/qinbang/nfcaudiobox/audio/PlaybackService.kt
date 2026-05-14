package com.qinbang.nfcaudiobox.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.qinbang.nfcaudiobox.MainActivity
import com.qinbang.nfcaudiobox.R
import com.qinbang.nfcaudiobox.data.db.AudioFile
import dagger.hilt.android.AndroidEntryPoint

/**
 * Foreground service that owns the single [ExoPlayer] for the whole app session.
 *
 * Lifetime model: started+bound from [PlaybackController]. Stays running across `unbind` so
 * the next tag scan doesn't pay startup latency. We never call `stopSelf`; the service goes
 * back to the "Idle" notification when playback ends and waits for the next [play] call.
 *
 * Audio focus is requested on every [play] and abandoned on [stop] / playback completion.
 * `AUDIOFOCUS_LOSS_TRANSIENT` pauses (keep position so we can resume); permanent loss stops.
 * `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` is treated as a hard pause: a half-volume mid-story
 * is more distracting for a toddler than a brief pause + resume.
 *
 * Wake lock is held only while audio is actually playing — released on stop, completion, or
 * transient pause — so an idle service doesn't drain battery.
 */
@AndroidEntryPoint
class PlaybackService : Service(), PlaybackEngine {

    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var player: ExoPlayer
    private lateinit var focusRequest: AudioFocusRequest

    private var currentTitle: String? = null
    private var hasAudioFocus = false
    private var notificationState: NotificationState = NotificationState.IDLE

    private val binder = LocalBinder()

    inner class LocalBinder : Binder() {
        val engine: PlaybackEngine get() = this@PlaybackService
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }

        ensureNotificationChannel()
        focusRequest = buildAudioFocusRequest()
        player = ExoPlayer.Builder(this).build().apply {
            addListener(playerListener)
        }
        // Promote to foreground immediately so we satisfy the 5s startForeground deadline
        // (Android 14) even if the very first command is a bind without a play().
        startForegroundIdle()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Re-assert foreground status defensively — some manufacturer skins send extra
        // start-commands after a bind churn.
        startForegroundIdle()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        releaseAudioFocus()
        if (wakeLock.isHeld) wakeLock.release()
        player.removeListener(playerListener)
        player.release()
        super.onDestroy()
    }

    // --- PlaybackEngine ------------------------------------------------------------------

    override fun play(audioFile: AudioFile) {
        if (!requestAudioFocus()) return

        currentTitle = audioFile.displayName
        player.setMediaItem(MediaItem.fromUri(Uri.parse(audioFile.storageUri)))
        player.prepare()
        player.playWhenReady = true

        // Refresh the wake lock on every play so a long session doesn't drift past the
        // first acquire. We use no explicit timeout: lifetime is bounded by paired
        // release() calls in stop / completion / error / transient-loss / onDestroy.
        if (wakeLock.isHeld) wakeLock.release()
        wakeLock.acquire()
        updateNotification(NotificationState.PLAYING)
    }

    override fun stop() {
        player.stop()
        player.clearMediaItems()
        currentTitle = null
        if (wakeLock.isHeld) wakeLock.release()
        releaseAudioFocus()
        updateNotification(NotificationState.IDLE)
    }

    // --- ExoPlayer lifecycle hooks ------------------------------------------------------

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                if (wakeLock.isHeld) wakeLock.release()
                releaseAudioFocus()
                currentTitle = null
                updateNotification(NotificationState.IDLE)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Per design §10: log, banner via UI later, keep service alive.
            if (wakeLock.isHeld) wakeLock.release()
            releaseAudioFocus()
            currentTitle = null
            updateNotification(NotificationState.IDLE)
        }
    }

    // --- Audio focus --------------------------------------------------------------------

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                stop()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Hard pause for both flavors of transient loss — see class KDoc.
                player.playWhenReady = false
                if (wakeLock.isHeld) wakeLock.release()
                updateNotification(NotificationState.PAUSED)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (player.mediaItemCount > 0) {
                    player.playWhenReady = true
                    if (!wakeLock.isHeld) wakeLock.acquire()
                    updateNotification(NotificationState.PLAYING)
                }
            }
        }
    }

    private fun buildAudioFocusRequest(): AudioFocusRequest {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        return AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val result = audioManager.requestAudioFocus(focusRequest)
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    private fun releaseAudioFocus() {
        if (!hasAudioFocus) return
        audioManager.abandonAudioFocusRequest(focusRequest)
        hasAudioFocus = false
    }

    // --- Notification -------------------------------------------------------------------

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.playback_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.playback_channel_description)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun startForegroundIdle() {
        val notification = buildNotification(NotificationState.IDLE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(state: NotificationState) {
        notificationState = state
        notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: NotificationState): Notification {
        val text = when (state) {
            NotificationState.PLAYING ->
                getString(R.string.playback_notification_playing, currentTitle ?: "")
            NotificationState.PAUSED ->
                getString(R.string.playback_notification_paused, currentTitle ?: "")
            NotificationState.IDLE ->
                getString(R.string.playback_notification_idle)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private enum class NotificationState { IDLE, PLAYING, PAUSED }

    companion object {
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TAG = "NfcAudioBox::Playback"
    }
}
