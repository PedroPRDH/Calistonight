// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

import java.io.Closeable

/** The Opus layout of one channel count, as Moonlight decodes it. */
internal class AudioLayout(val channels: Int, val streams: Int, val coupled: Int, val bitsPerSecond: Int) {
    /**
     * The same layout with more bits for music and films. The tablet's sound is stereo, so only
     * that layout gains; the client decodes either without being told.
     */
    fun richer(): AudioLayout = if (channels == 2) AudioLayout(channels, streams, coupled, RICH_STEREO) else this

    /**
     * The surround-params line of DESCRIBE. The order of the channel digits is the one
     * GeForce Experience uses, which the client converts back to ours (see Sunshine).
     */
    val surroundParams: String
        get() {
            val order = (0 until channels).toMutableList()
            if (channels > 2) order.add(order.removeAt(3))
            return "$channels$streams$coupled${order.joinToString("")}"
        }

    companion object {
        private const val RICH_STEREO = 256_000

        // Bit rates of Sunshine's normal quality.
        val ALL = listOf(
            AudioLayout(2, 1, 1, 96_000),
            AudioLayout(6, 4, 2, 256_000),
            AudioLayout(8, 5, 3, 450_000),
        )
    }
}

/**
 * Constant bit rate Opus (native library `calistonight_opus`): the client's error correction
 * needs packets of one size. Channels are encoded in input order.
 */
internal class OpusEncoder(private val layout: AudioLayout) : Closeable {
    private var handle: Long

    init {
        System.loadLibrary("calistonight_opus")
        val mapping = ByteArray(layout.channels) { it.toByte() }
        handle = nativeCreate(layout.channels, layout.streams, layout.coupled, mapping, layout.bitsPerSecond)
        check(handle != 0L) { "cannot create the Opus encoder" }
    }

    /** @return the bytes written to [output], or a negative Opus error. */
    fun encode(samples: ShortArray, samplesPerChannel: Int, output: ByteArray): Int {
        check(handle != 0L) { "closed" }
        require(samples.size >= samplesPerChannel * layout.channels)
        return nativeEncode(handle, samples, samplesPerChannel, output)
    }

    override fun close() {
        if (handle != 0L) nativeDestroy(handle)
        handle = 0
    }

    private external fun nativeCreate(channels: Int, streams: Int, coupled: Int, mapping: ByteArray, bitrate: Int): Long
    private external fun nativeEncode(handle: Long, pcm: ShortArray, frameSize: Int, output: ByteArray): Int
    private external fun nativeDestroy(handle: Long)
}
