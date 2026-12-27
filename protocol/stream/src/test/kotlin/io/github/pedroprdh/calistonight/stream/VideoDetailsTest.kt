// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoDetailsTest {
    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun picksTheLowestLevelThatFits() {
        assertEquals(31, h264Level(1280, 720, 30, 10_000))
        assertEquals(32, h264Level(1280, 720, 60, 20_000))
        assertEquals(42, h264Level(1920, 1080, 60, 20_000))
        assertEquals(50, h264Level(1920, 1080, 60, 80_000))
        assertEquals(52, h264Level(3840, 2160, 60, 80_000))
        assertEquals(31, hevcLevel(1280, 720, 30, 5_000))
        assertEquals(41, hevcLevel(1920, 1080, 60, 20_000))
        assertEquals(51, hevcLevel(3840, 2160, 30, 40_000))
        assertEquals(60, hevcLevel(7680, 4320, 60, 80_000))
    }

    @Test
    fun readsProfileAndLevelFromParameterSets() {
        assertEquals("profile High, level 4.2", declaredProfile(VideoCodec.H264, bytes("000000016764002aac000000")))
        assertEquals("profile Baseline, level 3.1", declaredProfile(VideoCodec.H264, bytes("00000001674200 1f".replace(" ", ""))))
        // VPS, then an SPS whose flags hold emulation prevention bytes.
        val hevc = bytes(
            "0000000140010c01ffff" +
                "00000001420101016000000300b0000003000003009 9a0".replace(" ", ""),
        )
        assertEquals("profile Main, Main tier, level 5.1", declaredProfile(VideoCodec.HEVC, hevc))
        assertNull(declaredProfile(VideoCodec.H264, bytes("0000000168ee3c80")))
        assertNull(declaredProfile(VideoCodec.HEVC, bytes("00000001420101")))
    }

    @Test
    fun measuresLatencyOnlyBetweenComparableClocks() {
        assertEquals(123, hostLatency(1_012_345, 1_000_000))
        assertEquals(0, hostLatency(1_000_000, 1_000_001))
        assertEquals(0, hostLatency(5_000_000_000, 0))
    }

    @Test
    fun theFrameHeaderCarriesTheLatency() {
        val packetizer = VideoPacketizer(packetSize = 1024, minParity = 0)
        val frame = EncodedFrame(ByteArray(100), 100, 0, keyFrame = true, codecConfig = null)
        var first: ByteArray? = null
        packetizer.packetize(frame, latency = 0x1234) { buffer, offset, length ->
            if (first == null) first = buffer.copyOfRange(offset, offset + length)
        }
        // After the RTP and video headers: type, then the latency, little-endian.
        assertEquals("013412", first!!.copyOfRange(32, 35).joinToString("") { "%02x".format(it) })
    }

    @Test
    fun readsTheColorsTheDecoderExpects() {
        fun color(mode: String) = Announcement.parse(
            listOf(
                "x-nv-video[0].clientViewportWd:1280",
                "x-nv-video[0].clientViewportHt:720",
                "x-nv-video[0].maxFPS:60",
                "x-nv-vqos[0].bw.maximumBitrateKbps:10000",
                "x-nv-video[0].packetSize:1024",
                mode,
            ).joinToString("") { "a=$it \r\n" },
        )!!.video.color

        assertNull(color("x-nv-video[0].other:1"))
        assertEquals(VideoColor(bt709 = false, fullRange = false), color("x-nv-video[0].encoderCscMode:0"))
        assertEquals(VideoColor(bt709 = true, fullRange = false), color("x-nv-video[0].encoderCscMode:2"))
        assertEquals(VideoColor(bt709 = false, fullRange = true), color("x-nv-video[0].encoderCscMode:1"))
    }
}
