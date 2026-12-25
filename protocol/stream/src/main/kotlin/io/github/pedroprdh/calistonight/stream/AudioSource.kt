// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

fun interface PcmSink {
    /** One frame of interleaved stereo samples. The array is only valid during the call. */
    fun onPcm(samples: ShortArray)
}

/** Captures the sound of a stream. [start] and [stop] come from one thread, never overlapping. */
interface AudioSource {
    /**
     * Starts delivering 48 kHz stereo frames of [samplesPerChannel] to [sink], at the pace the
     * sound is played. @return false if there is no sound to capture.
     */
    fun start(samplesPerChannel: Int, sink: PcmSink): Boolean

    /** When this returns, the sink is no longer called. */
    fun stop()

    /** For hosts without sound. */
    object None : AudioSource {
        override fun start(samplesPerChannel: Int, sink: PcmSink) = false
        override fun stop() = Unit
    }
}
