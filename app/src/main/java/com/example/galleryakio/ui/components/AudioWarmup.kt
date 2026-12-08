package com.example.galleryakio.ui.components

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import kotlin.concurrent.thread

/**
 * Wakes the phone's audio output while a video is still opening, by playing a moment of
 * silence on a thread of its own.
 *
 * With the output asleep (it is, a few seconds after the last sound), starting a video's sound
 * took 400 ms on a Galaxy A34: 140 ms of the player's playback thread waiting on audioserver
 * to make its AudioTrack, then the output warming up. The picture keeps time by the sound, so
 * the video showed its first frame, froze for those 400 ms, then skipped ahead. Started as
 * the viewer begins to open, that all happens during the opening motion instead.
 *
 * Silence mixes with whatever else is playing, and an AudioTrack asks for no audio focus.
 */
object AudioWarmup {
    private const val SAMPLE_RATE = 48_000
    private const val PLAY_MS = 600L
    /** One at a time, and none again while the output is surely still awake. */
    private const val AWAKE_MS = 3_000L

    @Volatile private var lastStart = 0L

    fun prime() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastStart < AWAKE_MS) return
        lastStart = now
        thread(name = "AudioWarmup", isDaemon = true) {
            runCatching {
                val minBuffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuffer)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                try {
                    val silence = ByteArray(minBuffer)
                    track.play()
                    val end = SystemClock.elapsedRealtime() + PLAY_MS
                    while (SystemClock.elapsedRealtime() < end) {
                        if (track.write(silence, 0, silence.size) < 0) break
                    }
                    track.stop()
                } finally {
                    track.release()
                }
            }
        }
    }
}
