// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import io.github.pedroprdh.calistonight.stream.AudioSource
import io.github.pedroprdh.calistonight.stream.PcmSink
import kotlin.concurrent.thread

/**
 * What other apps are playing, through the screen capture's [MediaProjection]. Apps can
 * refuse to be captured, and then they are silent here. Needs the record audio permission.
 */
class ScreenAudioSource(
    private val context: Context,
    private val projection: () -> MediaProjection?,
    private val log: (String) -> Unit,
) : AudioSource {
    private class Capture(val record: AudioRecord) {
        @Volatile var active = true
        lateinit var thread: Thread
    }

    private var capture: Capture? = null

    override fun start(samplesPerChannel: Int, sink: PcmSink): Boolean {
        stop()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            log("no sound: the record audio permission is missing")
            return false
        }
        val granted = projection() ?: return false
        val created = try {
            Capture(record(granted, samplesPerChannel)).also { it.record.startRecording() }
        } catch (e: RuntimeException) {
            log("no sound: $e")
            return false
        }
        capture = created
        created.thread = thread(name = "screen-audio", priority = Thread.MAX_PRIORITY) {
            read(created, ShortArray(samplesPerChannel * 2), sink)
        }
        return true
    }

    override fun stop() {
        val old = capture ?: return
        capture = null
        old.active = false
        try {
            old.record.stop() // wakes up a blocked read
        } catch (e: IllegalStateException) {
            log("stopping the sound capture: $e")
        }
        old.thread.join(1000)
        old.record.release()
    }

    @Suppress("MissingPermission") // Checked by the caller.
    private fun record(granted: MediaProjection, samplesPerChannel: Int): AudioRecord {
        val playback = AudioPlaybackCaptureConfiguration.Builder(granted)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minimum = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        return AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minimum, samplesPerChannel * BYTES_PER_SAMPLE * 4))
            .setAudioPlaybackCaptureConfig(playback)
            .build()
    }

    private fun read(source: Capture, frame: ShortArray, sink: PcmSink) {
        try {
            while (source.active) {
                var filled = 0
                while (filled < frame.size) {
                    val count = source.record.read(frame, filled, frame.size - filled)
                    if (count <= 0) {
                        if (source.active) log("the sound capture stopped: $count")
                        return
                    }
                    filled += count
                }
                sink.onPcm(frame)
            }
        } catch (e: RuntimeException) {
            if (source.active) log("the sound capture failed: $e")
        }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val BYTES_PER_SAMPLE = 4 // 16-bit stereo
    }
}
