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
    fun mapsStretchedAndCroppedPictures() {
        val stretched = ScreenMapping(1920, 1080, 3200, 2136, PictureMode.STRETCH)
        assertEquals(0f, stretched.x(0f), 0.01f)
        assertEquals(1068f, stretched.y(0.5f), 1f)
        assertEquals(800f, stretched.x(0.25f), 1f)
        // Cropped, the width fills the picture and 168 screen rows are lost above and below.
        val cropped = ScreenMapping(1920, 1080, 3200, 2136, PictureMode.CROP)
        assertEquals(800f, cropped.x(0.25f), 1f)
        assertEquals(168f, cropped.y(0f), 1f)
        assertEquals(1968f, cropped.y(1f), 1f)
    }

    @Test
    fun centresTheCropWhereTheAppCentredItsPicture() {
        // A 2400×1080 phone with a camera taking 80 pixels on the left; a 16:9 crop keeps 1920.
        fun shift(before: Int, after: Int) = CropCentering.shift(before, after, 80, 0, 2400)
        assertEquals(40, shift(280, 200)) // a video centred clear of the camera
        assertEquals(40, shift(80, 0)) // an app filling what is left
        assertEquals(0, shift(240, 240)) // a video centred on the whole screen
        assertEquals(0, shift(0, 0))
        assertNull(shift(700, 200)) // a scene dark on one side says nothing
        assertNull(shift(2400, 2400))
        // The phone turned the other way round.
        assertEquals(-40, CropCentering.shift(200, 280, 0, 80, 2400))
    }

    @Test
    fun touchesFollowAShiftedCrop() {
        val mapping = ScreenMapping(1920, 1080, 2400, 1080, PictureMode.CROP, shiftX = 40)
        assertEquals(1240f, mapping.x(0.5f), 1f)
        assertEquals(280f, mapping.x(0f), 1f)
    }

    @Test
    fun shapesTheScreenLikeThePicture() {
        assertEquals(3200 to 1800, shapedScreenSize(3200, 2136, 1920, 1080))
        // A panel that is natural in portrait.
        assertEquals(1800 to 3200, shapedScreenSize(2136, 3200, 1920, 1080))
        assertEquals(2848 to 2136, shapedScreenSize(3200, 2136, 1440, 1080))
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
