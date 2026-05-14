package com.qinbang.nfcaudiobox.audio

import com.qinbang.nfcaudiobox.data.db.AudioFile

/**
 * Surface the [PlaybackService] exposes to its bound clients. Lives behind a thin interface so
 * unit tests can drive [PlaybackController] without spinning up a real Service / ExoPlayer.
 */
interface PlaybackEngine {
    fun play(audioFile: AudioFile)
    fun stop()
}
