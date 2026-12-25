// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.input

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputTest {
    @Test
    fun mapsAWideStreamOfATallerScreen() {
        // 3200×2136 inside 1920×1080: the screen takes 1618 pixels, with bars at the sides.
        val mapping = ScreenMapping(1920, 1080, 3200, 2136)
        assertEquals(1600f, mapping.x(0.5f), 1f)
        assertEquals(1068f, mapping.y(0.5f), 1f)
        assertEquals(0f, mapping.x(0f), 0f) // on the bar
        assertEquals(3199f, mapping.x(1f), 0f)
    }

    @Test
    fun rejectsTruncatedPackets() {
        assertNull(InputParser.parse(ByteArray(3)))
        assertNull(InputParser.parse(byteArrayOf(0, 0, 0, 100, 7, 0, 0, 0, 0, 1, 0, 1)))
        assertNull(InputParser.parse(byteArrayOf(0, 0, 0, 4, 7, 0, 0, 0)))
    }

    @Test
    fun encodesGamepadState() {
        val report = HidGamepad.report(RemoteEvent.Gamepad(0, 1, 0x1000 or 0x0001, 255, 0, 32767, 32767, 0, -32768))
        assertArrayEquals(
            byteArrayOf(1, 0, 0, -1, 0x7F, 1, -128, 0, 0, -1, 0x7F, -1, 0),
            report,
        )
    }

    @Test
    fun mapsLettersAndArrows() {
        assertEquals(29, KeyMap.androidKeyCode(0x41))
        assertEquals(19, KeyMap.androidKeyCode(0x26))
        assertNull(KeyMap.androidKeyCode(0xFF))
    }
}
