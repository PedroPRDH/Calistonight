// SPDX-License-Identifier: GPL-3.0-only
// Packet layout adapted from MoonlightSession.java of moonlight-host-android (c) Rasul
// Nurmamedow, GPL-3.0, which follows Sunshine's stream.cpp.
package io.github.pedroprdh.calistonight.stream

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Cuts encoded frames into the UDP datagrams Moonlight expects, with parity packets.
 *
 * Each datagram is [packetSize] + 16 bytes: RTP header (12) + 4 reserved, the GameStream video
 * header (16), then payload. The payload of a frame starts with an 8-byte frame header.
 */
internal class VideoPacketizer(
    private val packetSize: Int,
    private val minParity: Int,
    private val fecPercent: Int = 20,
) {
    private var sequence = 0
    private var frameIndex = 1
    private var sentKeyFrame = false
    private var shards = ByteArray(0)

    private val datagramSize = packetSize + 16
    private val payloadPerPacket = packetSize - 16

    /**
     * Calls [send] once per datagram with a slice of a shared buffer.
     * @param latency from capture to now in tenths of a millisecond, 0 if unknown.
     * @return false if the frame was skipped: too large, or no key frame has been sent yet.
     */
    fun packetize(
        frame: EncodedFrame,
        latency: Int = 0,
        send: (buffer: ByteArray, offset: Int, length: Int) -> Unit,
    ): Boolean {
        if (!frame.keyFrame && !sentKeyFrame) return false
        val config = frame.codecConfig?.takeIf { frame.keyFrame }
        val configLength = config?.size ?: 0
        val frameLength = FRAME_HEADER + configLength + frame.length
        val totalPackets = (frameLength + payloadPerPacket - 1) / payloadPerPacket

        // A frame is split in at most 4 FEC blocks of at most 255 shards each. Huge frames
        // go without parity, as in Sunshine.
        var percent = fecPercent
        val maxDataPerBlock = 255 * 100 / (100 + fecPercent)
        var blocks = (totalPackets + maxDataPerBlock - 1) / maxDataPerBlock
        if (blocks > MAX_BLOCKS) {
            percent = 0
            blocks = (totalPackets + 254) / 255
            if (blocks > MAX_BLOCKS) return false
        }

        val header = ByteArray(FRAME_HEADER)
        header[0] = 0x01
        header[1] = latency.toByte()
        header[2] = (latency shr 8).toByte()
        header[3] = if (frame.keyFrame) 2 else 1
        val lastPayload = (frameLength - 1) % payloadPerPacket + 1
        header[4] = lastPayload.toByte()
        header[5] = (lastPayload shr 8).toByte()

        val timestamp = (frame.presentationTimeUs * 9 / 100).toInt() // 90 kHz
        val perBlock = (totalPackets + blocks - 1) / blocks
        var packet = 0

        for (block in 0 until blocks) {
            val count = minOf(perBlock, totalPackets - packet)
            if (count <= 0) break

            var parity = 0
            var blockPercent = percent
            if (percent > 0) {
                parity = (count * percent + 99) / 100
                if (parity < minParity) {
                    parity = minParity
                    blockPercent = 100 * parity / count
                }
                parity = minOf(parity, 255 - count)
            }
            val total = count + parity
            if (shards.size < total * datagramSize) shards = ByteArray(total * datagramSize)
            shards.fill(0, 0, total * datagramSize)
            val buffer = ByteBuffer.wrap(shards)
            val blockByte = ((block shl 4) or ((blocks - 1) shl 6)).toByte()

            // Data shards carry what parity must protect.
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                val at = i * datagramSize
                buffer.putInt(at + 16, ((sequence + i) and 0xFFFFFF) shl 8)
                buffer.putInt(at + 20, frameIndex)
                var flags = FLAG_PICTURE
                if (i == 0) flags = flags or FLAG_START
                if (i == count - 1) flags = flags or FLAG_END
                shards[at + 24] = flags.toByte()
                shards[at + 26] = 0x10
                shards[at + 27] = blockByte
                copyPayload(header, config, configLength, frame, packet * payloadPerPacket, at + HEADERS)
                packet++
            }
            if (parity > 0) ReedSolomon.encode(shards, count, parity, datagramSize)

            // Fields the client rewrites on recovered packets are filled in after parity.
            for (i in 0 until total) {
                val at = i * datagramSize
                buffer.order(ByteOrder.BIG_ENDIAN)
                shards[at] = 0x90.toByte()
                shards[at + 1] = 0
                buffer.putShort(at + 2, (sequence + i).toShort())
                buffer.putInt(at + 4, timestamp)
                buffer.putInt(at + 8, 0)
                buffer.order(ByteOrder.LITTLE_ENDIAN)
                buffer.putInt(at + 20, frameIndex)
                shards[at + 27] = blockByte
                buffer.putInt(at + 28, (i shl 12) or (count shl 22) or (blockPercent shl 4))
                send(shards, at, datagramSize)
            }
            sequence += total
        }
        frameIndex++
        if (frame.keyFrame) sentKeyFrame = true
        return true
    }

    /** Copies one packet worth of frame header + codec config + data, starting at [position]. */
    private fun copyPayload(
        header: ByteArray,
        config: ByteArray?,
        configLength: Int,
        frame: EncodedFrame,
        position: Int,
        destination: Int,
    ) {
        var from = position
        var to = destination
        var remaining = payloadPerPacket
        val dataStart = header.size + configLength
        val end = dataStart + frame.length
        while (remaining > 0 && from < end) {
            val copied: Int
            if (from < header.size) {
                copied = minOf(remaining, header.size - from)
                header.copyInto(shards, to, from, from + copied)
            } else if (from < dataStart) {
                copied = minOf(remaining, dataStart - from)
                config!!.copyInto(shards, to, from - header.size, from - header.size + copied)
            } else {
                copied = minOf(remaining, end - from)
                frame.data.copyInto(shards, to, from - dataStart, from - dataStart + copied)
            }
            from += copied
            to += copied
            remaining -= copied
        }
    }

    private companion object {
        const val FRAME_HEADER = 8
        const val HEADERS = 32
        const val MAX_BLOCKS = 4
        const val FLAG_PICTURE = 0x1
        const val FLAG_END = 0x2
        const val FLAG_START = 0x4
    }
}
