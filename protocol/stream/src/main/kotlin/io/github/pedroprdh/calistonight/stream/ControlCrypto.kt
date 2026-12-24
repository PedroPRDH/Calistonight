// SPDX-License-Identifier: GPL-3.0-only
// Adapted from MoonlightSession.java of moonlight-host-android (c) Rasul Nurmamedow, GPL-3.0.
package io.github.pedroprdh.calistonight.stream

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM framing of the control stream. Wire format: type 0x0001, length, sequence number,
 * 16-byte tag, ciphertext. The key only travels inside the HTTPS launch request, so a message
 * that decrypts comes from the client that launched.
 */
internal class ControlCrypto(private val key: SecretKey) {
    /** Set from the client's ANNOUNCE: newer clients use a 12-byte IV with a direction tag. */
    @Volatile
    var version2 = true

    private var sendSequence = 0

    /** @return the inner message, or null if this is not an authentic encrypted message. */
    fun decrypt(message: ByteArray, length: Int): ByteArray? {
        if (length < HEADER + TAG) return null
        val header = ByteBuffer.wrap(message, 0, length).order(ByteOrder.LITTLE_ENDIAN)
        if (header.getShort(0).toInt() != ENCRYPTED) return null
        val declared = header.getShort(2).toInt() and 0xFFFF
        if (declared < 4 + TAG || 4 + declared > length) return null
        val sequence = header.getInt(4)

        // Java wants ciphertext followed by the tag; the wire has the tag first.
        val cipherLength = declared - 4 - TAG
        val input = ByteArray(cipherLength + TAG)
        message.copyInto(input, 0, HEADER + TAG, HEADER + TAG + cipherLength)
        message.copyInto(input, cipherLength, HEADER, HEADER + TAG)
        return try {
            cipher(Cipher.DECRYPT_MODE, sequence, CLIENT).doFinal(input)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    fun encrypt(plain: ByteArray): ByteArray {
        val sequence = sendSequence++
        val output = cipher(Cipher.ENCRYPT_MODE, sequence, HOST).doFinal(plain)
        val cipherLength = output.size - TAG
        val message = ByteBuffer.allocate(HEADER + TAG + cipherLength).order(ByteOrder.LITTLE_ENDIAN)
        message.putShort(ENCRYPTED.toShort())
        message.putShort((4 + TAG + cipherLength).toShort())
        message.putInt(sequence)
        message.put(output, cipherLength, TAG)
        message.put(output, 0, cipherLength)
        return message.array()
    }

    private fun cipher(mode: Int, sequence: Int, origin: Char): Cipher {
        val iv = ByteArray(if (version2) 12 else 16)
        if (version2) {
            for (i in 0 until 4) iv[i] = (sequence ushr (8 * i)).toByte()
            iv[10] = origin.code.toByte()
            iv[11] = 'C'.code.toByte()
        } else {
            iv[0] = sequence.toByte()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG * 8, iv)) }
    }

    private companion object {
        const val ENCRYPTED = 0x0001
        const val HEADER = 8
        const val TAG = 16
        const val CLIENT = 'C'
        const val HOST = 'H'
    }
}
