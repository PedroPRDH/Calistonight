// SPDX-License-Identifier: GPL-3.0-only
// Wire format of Sunshine's video encryption (stream.cpp), as moonlight-common-c reads it.
package io.github.pedroprdh.calistonight.stream

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM over whole video datagrams, after error correction: 12-byte IV, frame number,
 * 16-byte tag, then the encrypted datagram. One instance per session, since an IV must never
 * repeat under a key. Not thread-safe.
 */
internal class VideoEncryption(private val key: SecretKey) {
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val iv = ByteArray(IV).also { it[IV - 1] = 'V'.code.toByte() } // apart from the control IVs
    private var counter = 0L
    private var sealed = ByteArray(0)

    /**
     * Encrypts one video datagram.
     * @return a shared buffer holding [length] + [OVERHEAD] bytes to send, valid until the next call.
     */
    fun seal(datagram: ByteArray, offset: Int, length: Int): ByteArray {
        // Java writes the tag after the ciphertext; it is then moved into the header.
        if (sealed.size < length + OVERHEAD + TAG) sealed = ByteArray(length + OVERHEAD + TAG)
        for (i in 0 until 8) iv[i] = (counter ushr (8 * i)).toByte()
        counter++
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG * 8, iv))
        cipher.doFinal(datagram, offset, length, sealed, OVERHEAD)
        iv.copyInto(sealed, 0)
        datagram.copyInto(sealed, IV, offset + FRAME_NUMBER, offset + FRAME_NUMBER + 4)
        sealed.copyInto(sealed, IV + 4, OVERHEAD + length, OVERHEAD + length + TAG)
        return sealed
    }

    companion object {
        const val OVERHEAD = 32
        private const val IV = 12
        private const val TAG = 16

        /** Where the video header of a datagram keeps its frame number, little-endian. */
        private const val FRAME_NUMBER = 20
    }
}
