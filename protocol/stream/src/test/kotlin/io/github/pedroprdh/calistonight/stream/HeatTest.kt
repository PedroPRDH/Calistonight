// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeatTest {
    private val governor = HeatGovernor(cooldownNanos = 100)

    @Test
    fun risesAtOnceAndOnlyFromSevere() {
        assertFalse(governor.update(2, 0))
        assertEquals(Heat.NORMAL, governor.heat)
        assertTrue(governor.update(3, 1))
        assertEquals(Heat.HOT, governor.heat)
        assertTrue(governor.update(5, 2))
        assertEquals(Heat.CRITICAL, governor.heat)
        assertNull(governor.waitNanos(2))
    }

    @Test
    fun fallsOnlyAfterStayingCooler() {
        governor.update(3, 0)
        assertFalse(governor.update(1, 10))
        assertEquals(100L, governor.waitNanos(10))
        assertFalse(governor.update(1, 109))
        assertEquals(Heat.HOT, governor.heat)
        assertTrue(governor.update(1, 110))
        assertEquals(Heat.NORMAL, governor.heat)
        assertNull(governor.waitNanos(110))
    }

    @Test
    fun heatingAgainRestartsTheWait() {
        governor.update(3, 0)
        governor.update(2, 10)
        assertFalse(governor.update(3, 50))
        assertNull(governor.waitNanos(50))
        assertFalse(governor.update(2, 120))
        assertEquals(Heat.HOT, governor.heat)
        assertTrue(governor.update(2, 220))
    }
}

class AnnouncementTest {
    private val sdp = listOf(
        "x-nv-video[0].clientViewportWd:1920",
        "x-nv-video[0].clientViewportHt:1080",
        "x-nv-video[0].maxFPS:60",
        "x-nv-vqos[0].bw.maximumBitrateKbps:20000",
        "x-nv-video[0].packetSize:1024",
    )

    private fun parse(extra: List<String>) =
        Announcement.parse((sdp + extra).joinToString("") { "a=$it \r\n" })!!

    @Test
    fun readsWhatDecidesPriorityAndReferenceFrames() {
        val asked = parse(
            listOf(
                "x-nv-video[0].maxNumReferenceFrames:1",
                "x-nv-vqos[0].qosTrafficType:5",
                "x-nv-aqos.qosTrafficType:4",
            ),
        )
        assertEquals(listOf(1, 5, 4), listOf(asked.referenceFrames, asked.videoQos, asked.audioQos))
        val silent = parse(emptyList())
        assertEquals(listOf(0, 0, 0), listOf(silent.referenceFrames, silent.videoQos, silent.audioQos))
    }
}
