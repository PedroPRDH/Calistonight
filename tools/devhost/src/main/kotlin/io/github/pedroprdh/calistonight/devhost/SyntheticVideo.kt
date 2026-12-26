// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.devhost

import io.github.pedroprdh.calistonight.stream.EncodedFrame
import io.github.pedroprdh.calistonight.stream.FrameSink
import io.github.pedroprdh.calistonight.stream.VideoCodec
import io.github.pedroprdh.calistonight.stream.VideoConfig
import io.github.pedroprdh.calistonight.stream.VideoSource
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Frames that are shaped like H.264 or HEVC (start codes and NAL types) but hold random bytes, in sizes
 * from one packet to several FEC blocks. Enough to test the transport; not decodable.
 */
class SyntheticVideo(record: File?) : VideoSource {
    private val record = record?.let { DataOutputStream(it.outputStream().buffered()) }
    private val random = Random(1)
    private var counter = 0
    private var worker: Thread? = null

    @Volatile private var running = false
    @Volatile private var keyFrameWanted = true
    private var hevc = false

    override fun unavailableReason(): String? = null

    override fun offersHevc(): Boolean = true

    override fun adaptsBitrate(): Boolean = true

    override fun start(config: VideoConfig, sink: FrameSink) {
        hevc = config.codec == VideoCodec.HEVC
        running = true
        keyFrameWanted = true
        worker = thread(name = "synthetic-video") {
            val interval = 1_000_000_000L / config.fps
            var next = System.nanoTime()
            while (running) {
                sink.onFrame(nextFrame(next / 1000))
                next += interval
                LockSupport.parkNanos(next - System.nanoTime())
            }
        }
    }

    override fun requestKeyFrame() {
        keyFrameWanted = true
    }

    override fun stop() {
        running = false
        worker?.join()
        worker = null
        record?.flush()
    }

    private fun nextFrame(timeUs: Long): EncodedFrame {
        val key = keyFrameWanted
        keyFrameWanted = false
        val number = counter++
        val size = when {
            key -> 300_000
            number % 40 == 39 -> 450_000
            number % 2 == 0 -> 12_000
            else -> 700
        }
        // No zero bytes in the body, so it cannot contain a start code. The number makes it unique.
        val body = ByteArray(size) { (1 + random.nextInt(255)).toByte() }
        "%08d".format(number).toByteArray().copyInto(body)
        val picture = when {
            !hevc -> byteArrayOf(if (key) 0x65 else 0x41)
            key -> byteArrayOf(0x26, 0x01) // IDR_W_RADL
            else -> byteArrayOf(0x02, 0x01) // TRAIL_R
        }
        val data = START_CODE + picture + body
        val config = if (!key) null else if (hevc) VPS_SPS_AND_PPS else SPS_AND_PPS
        record?.apply {
            writeInt((config?.size ?: 0) + data.size)
            config?.let { write(it) }
            write(data)
            flush()
        }
        return EncodedFrame(data, data.size, timeUs, key, config)
    }

    private companion object {
        val START_CODE = byteArrayOf(0, 0, 0, 1)
        val SPS_AND_PPS = START_CODE + byteArrayOf(0x67, 0x42, 0x1f, 0x5a, 0x71) +
            START_CODE + byteArrayOf(0x68, 0x31, 0x3c, 0x2d)
        val VPS_SPS_AND_PPS = START_CODE + byteArrayOf(0x40, 0x01, 0x5a, 0x71) +
            START_CODE + byteArrayOf(0x42, 0x01, 0x1f, 0x3b) + START_CODE + byteArrayOf(0x44, 0x01, 0x3c, 0x2d)
    }
}
