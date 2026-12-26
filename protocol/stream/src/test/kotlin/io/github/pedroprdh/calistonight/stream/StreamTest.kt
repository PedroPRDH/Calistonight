// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val SECOND = 1_000_000_000L

class BitrateControllerTest {
    private val controller = BitrateController(0)
    private var frames = 0

    /** Advances to [second], with 60 frames for each second since the last call. */
    private fun at(second: Int): Int? {
        frames = second * 60
        return controller.update(second * SECOND, frames)
    }

    @Test
    fun keyFrameRequestsWhileStartingAreIgnored() {
        controller.onLostFrame()
        assertNull(at(2))
        assertEquals(100, controller.percent)
    }

    @Test
    fun lossLowersItAndCalmRaisesItBack() {
        at(6)
        controller.onLostFrame()
        assertEquals(75, at(8))
        assertNull(at(10))
        assertNull(at(16))
        assertEquals(82, at(18))
        var second = 18
        while (second < 200) {
            second += 2
            at(second)
        }
        assertEquals(100, controller.percent)
    }

    @Test
    fun aFewRepairedFramesChangeNothing() {
        at(6)
        repeat(3) { controller.onRepairedFrame(it) }
        assertNull(at(8))
    }

    @Test
    fun manyRepairedFramesLowerIt() {
        at(6)
        repeat(30) { controller.onRepairedFrame(it) }
        assertEquals(90, at(8))
    }

    @Test
    fun itNeverGoesBelowAQuarter() {
        var second = 6
        at(second)
        repeat(20) {
            controller.onLostFrame()
            second += 2
            at(second)
        }
        assertEquals(25, controller.percent)
    }
}

class VideoEncryptionTest {
    private val key = SecretKeySpec(ByteArray(16) { it.toByte() }, "AES")

    @Test
    fun sealedDatagramsDecryptAsTheClientDoes() {
        val encryption = VideoEncryption(key)
        val datagram = ByteArray(1100) { (it * 7).toByte() }
        val first = open(encryption.seal(datagram, 40, 1000), 1000)
        assertArrayEquals(datagram.copyOfRange(40, 1040), first.plain)
        assertArrayEquals(datagram.copyOfRange(60, 64), first.frameNumber)
        val second = open(encryption.seal(datagram, 40, 1000), 1000)
        assertArrayEquals(first.plain, second.plain)
        assertFalse("an IV must not repeat", first.iv.contentEquals(second.iv))
    }

    @Test
    fun namesTheNalUnitsOfBothCodecs() {
        val hevc = byteArrayOf(0, 0, 0, 1, 0x40, 1, 9, 0, 0, 0, 1, 0x42, 1, 0, 0, 1, 0x44, 1, 0, 0, 1, 0x26, 1)
        assertEquals(listOf(32, 33, 34, 19), nalTypes(VideoCodec.HEVC, hevc))
        val h264 = byteArrayOf(0, 0, 0, 1, 0x67, 9, 0, 0, 0, 1, 0x68, 9, 0, 0, 1, 0x65, 9)
        assertEquals(listOf(7, 8, 5), nalTypes(VideoCodec.H264, h264))
    }

    private class Opened(val iv: ByteArray, val frameNumber: ByteArray, val plain: ByteArray)

    private fun open(sealed: ByteArray, length: Int): Opened {
        val iv = sealed.copyOfRange(0, 12)
        val input = sealed.copyOfRange(32, 32 + length) + sealed.copyOfRange(16, 32) // Java wants the tag last
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return Opened(iv, sealed.copyOfRange(12, 16), cipher.doFinal(input))
    }
}
