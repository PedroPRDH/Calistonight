// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

/** What the client asked for. [bitrateKbps] already leaves room for error correction. */
data class VideoConfig(val width: Int, val height: Int, val fps: Int, val bitrateKbps: Int)

/** One H.264 access unit in Annex B form. The arrays are only valid during [FrameSink.onFrame]. */
class EncodedFrame(
    val data: ByteArray,
    val length: Int,
    val presentationTimeUs: Long,
    val keyFrame: Boolean,
    /** SPS and PPS, which must precede every key frame. */
    val codecConfig: ByteArray?,
)

fun interface FrameSink {
    fun onFrame(frame: EncodedFrame)
}

/** Produces the video of a stream. [start] and [stop] come from one thread, never overlapping. */
interface VideoSource {
    /** Null if a stream can start now, otherwise the reason, which Moonlight shows. */
    fun unavailableReason(): String?

    /** Starts producing frames into [sink], the first one a key frame. */
    fun start(config: VideoConfig, sink: FrameSink)

    /** Asks for a key frame soon. Called from any thread, also when stopped. */
    fun requestKeyFrame()

    fun stop()
}
