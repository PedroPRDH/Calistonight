// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

enum class VideoCodec { H264, HEVC }

/** How the decoder expects RGB to have become luma and chroma. */
data class VideoColor(val bt709: Boolean, val fullRange: Boolean)

/** What the client asked for. [bitrateKbps] already leaves room for error correction. */
data class VideoConfig(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateKbps: Int,
    val codec: VideoCodec = VideoCodec.H264,
    /** Null if the client did not say. */
    val color: VideoColor? = null,
)

/** One H.264 or HEVC access unit in Annex B form. The arrays are only valid during [FrameSink.onFrame]. */
class EncodedFrame(
    val data: ByteArray,
    val length: Int,
    val presentationTimeUs: Long,
    val keyFrame: Boolean,
    /** SPS and PPS (and VPS for HEVC), which must precede every key frame. */
    val codecConfig: ByteArray?,
)

fun interface FrameSink {
    fun onFrame(frame: EncodedFrame)
}

/** Produces the video of a stream. [start] and [stop] come from one thread, never overlapping. */
interface VideoSource {
    /** Null if a stream can start now, otherwise the reason, which Moonlight shows. */
    fun unavailableReason(): String?

    /** Whether clients may ask for HEVC; H.264 is always possible. Any thread. */
    fun offersHevc(): Boolean = false

    /** Whether the user would rather have quality, for watching more than for playing. */
    fun favorsQuality(): Boolean = false

    /** Whether the bitrate should follow what the network can carry. */
    fun adaptsBitrate(): Boolean = false

    /** Encodes at [percent] of the bitrate it started with. Any thread, also when stopped. */
    fun setBitratePercent(percent: Int) {}

    /** Takes up limits that changed during a stream. Same thread as [start] and [stop]. */
    fun applyLimits() {}

    /** Starts producing frames into [sink], the first one a key frame. */
    fun start(config: VideoConfig, sink: FrameSink)

    /** Asks for a key frame soon. Called from any thread, also when stopped. */
    fun requestKeyFrame()

    fun stop()
}
