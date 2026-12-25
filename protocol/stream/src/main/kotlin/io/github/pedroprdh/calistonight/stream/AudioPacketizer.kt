// SPDX-License-Identifier: GPL-3.0-only
// Packet layout and parity matrix follow audioBroadcastThread of Sunshine's stream.cpp.
package io.github.pedroprdh.calistonight.stream

import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.IvParameterSpec

/**
 * Turns Opus frames into RTP packets, adding two parity packets to every four. All frames must
 * have the same length. Not thread safe.
 */
internal class AudioPacketizer(
    private val packetDurationMs: Int,
    /** Null sends the audio in the clear. */
    private val key: SecretKey?,
    private val keyId: Int,
) {
    private val cipher = key?.let { Cipher.getInstance("AES/CBC/PKCS5Padding") }
    private var sequence = 0
    private var timestamp = 0
    private var blockTimestamp = 0
    private var shards = ByteArray(0)
    private var shardSize = 0

    fun packetize(opus: ByteArray, length: Int, send: (ByteArray) -> Unit) {
        val payload = encrypt(opus, length)
        val index = sequence % DATA_SHARDS
        if (index == 0) {
            shardSize = payload.size
            if (shards.size != shardSize * (DATA_SHARDS + PARITY_SHARDS)) {
                shards = ByteArray(shardSize * (DATA_SHARDS + PARITY_SHARDS))
            }
            blockTimestamp = timestamp
        }
        check(payload.size == shardSize) { "audio frames must have a constant size" }
        payload.copyInto(shards, index * shardSize)

        val packet = ByteBuffer.allocate(RTP_HEADER + payload.size)
        putRtp(packet, DATA_TYPE, sequence, timestamp)
        packet.put(payload)
        send(packet.array())

        if (index == DATA_SHARDS - 1) sendParity(send)
        sequence = (sequence + 1) and 0xFFFF
        timestamp += packetDurationMs
    }

    private fun sendParity(send: (ByteArray) -> Unit) {
        ReedSolomon.encode(shards, DATA_SHARDS, PARITY_SHARDS, shardSize, PARITY_MATRIX)
        val base = sequence - (DATA_SHARDS - 1)
        for (parity in 0 until PARITY_SHARDS) {
            val packet = ByteBuffer.allocate(RTP_HEADER + FEC_HEADER + shardSize)
            putRtp(packet, PARITY_TYPE, sequence + parity + 1, 0)
            packet.put(parity.toByte())
            packet.put(DATA_TYPE.toByte())
            packet.putShort(base.toShort())
            packet.putInt(blockTimestamp)
            packet.putInt(0) // SSRC
            packet.put(shards, (DATA_SHARDS + parity) * shardSize, shardSize)
            send(packet.array())
        }
    }

    private fun putRtp(packet: ByteBuffer, type: Int, sequence: Int, timestamp: Int) {
        packet.put(0x80.toByte())
        packet.put(type.toByte())
        packet.putShort(sequence.toShort())
        packet.putInt(timestamp)
        packet.putInt(0) // SSRC
    }

    private fun encrypt(opus: ByteArray, length: Int): ByteArray {
        val cipher = cipher ?: return opus.copyOf(length)
        val iv = ByteArray(16)
        ByteBuffer.wrap(iv).putInt(keyId + sequence)
        cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
        return cipher.doFinal(opus, 0, length)
    }

    private companion object {
        const val DATA_SHARDS = 4
        const val PARITY_SHARDS = 2
        const val DATA_TYPE = 97
        const val PARITY_TYPE = 127
        const val RTP_HEADER = 12
        const val FEC_HEADER = 12

        // Audio uses the matrix of OpenFEC rather than the one the video uses.
        val PARITY_MATRIX = intArrayOf(0x77, 0x40, 0x38, 0x0E, 0xC7, 0xA7, 0x0D, 0x6C)
    }
}
