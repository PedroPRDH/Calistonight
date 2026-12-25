// SPDX-License-Identifier: GPL-3.0-only
// Using UHID to get real input devices without root is the approach of scrcpy (Apache-2.0).
package io.github.pedroprdh.calistonight.input

import java.nio.ByteBuffer
import java.nio.ByteOrder

private fun descriptor(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

/** A relative mouse with five buttons and two wheels, so Android shows its own pointer. */
object HidMouse {
    val DESCRIPTOR = descriptor(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06,
        0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0,
    )

    /** The HID button bit of a GameStream mouse button, 0 if unknown. */
    fun buttonBit(button: Int): Int = when (button) {
        1 -> 0x01 // left
        2 -> 0x04 // middle
        3 -> 0x02 // right
        4 -> 0x08 // back
        5 -> 0x10 // forward
        else -> 0
    }

    fun report(buttons: Int, dx: Int = 0, dy: Int = 0, wheel: Int = 0, pan: Int = 0): ByteArray =
        ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
            .put(buttons.toByte())
            .putShort(dx.coerceIn(-32767, 32767).toShort())
            .putShort(dy.coerceIn(-32767, 32767).toShort())
            .put(wheel.coerceIn(-127, 127).toByte())
            .put(pan.coerceIn(-127, 127).toByte())
            .array()
}

/** A gamepad laid out the way Android's generic key layout expects. */
object HidGamepad {
    val DESCRIPTOR = descriptor(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
        0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
        0x65, 0x00, 0x45, 0x00, 0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
        0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x04, 0x81, 0x02,
        0x05, 0x02, 0x09, 0xC5, 0x09, 0xC4, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
        0xC0,
    )

    // GameStream flag to HID button number (1 is BTN_SOUTH, which Android calls A).
    private val buttons = listOf(
        0x1000 to 1, // A
        0x2000 to 2, // B
        0x4000 to 4, // X
        0x8000 to 5, // Y
        0x0100 to 7, // LB
        0x0200 to 8, // RB
        0x0020 to 11, // back / select
        0x0010 to 12, // play / start
        0x0400 to 13, // guide
        0x0040 to 14, // left stick
        0x0080 to 15, // right stick
    )

    fun report(state: RemoteEvent.Gamepad): ByteArray {
        var pressed = 0
        for ((flag, number) in buttons) if (state.buttons and flag != 0) pressed = pressed or (1 shl (number - 1))
        return ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(pressed.toShort())
            .put(hat(state.buttons).toByte())
            .putShort(axis(state.leftX))
            .putShort(axis(-state.leftY)) // HID grows downwards
            .putShort(axis(state.rightX))
            .putShort(axis(-state.rightY))
            .put(state.leftTrigger.toByte())
            .put(state.rightTrigger.toByte())
            .array()
    }

    private fun axis(value: Int) = value.coerceIn(-32767, 32767).toShort()

    /** 0 is up, then clockwise; 8 is centred. */
    private fun hat(flags: Int): Int {
        val y = (if (flags and 0x0002 != 0) 1 else 0) - (if (flags and 0x0001 != 0) 1 else 0)
        val x = (if (flags and 0x0008 != 0) 1 else 0) - (if (flags and 0x0004 != 0) 1 else 0)
        return when {
            y < 0 -> if (x > 0) 1 else if (x < 0) 7 else 0
            y > 0 -> if (x > 0) 3 else if (x < 0) 5 else 4
            x > 0 -> 2
            x < 0 -> 6
            else -> 8
        }
    }
}

/** The messages of `/dev/uhid` (linux/uhid.h). The kernel accepts them without the unused tail. */
object Uhid {
    fun create(name: String, descriptor: ByteArray): ByteArray {
        val message = ByteBuffer.allocate(280 + descriptor.size).order(ByteOrder.LITTLE_ENDIAN)
        message.putInt(11) // UHID_CREATE2
        val text = name.toByteArray()
        message.put(text, 0, minOf(text.size, 127))
        message.position(4 + 128 + 64 + 64) // phys and uniq stay empty
        message.putShort(descriptor.size.toShort())
        message.putShort(0x06) // BUS_VIRTUAL
        message.putInt(0x1209) // vendor: pid.codes, for open source projects
        message.putInt(0x0001) // product
        message.putInt(1) // version
        message.putInt(0) // country
        message.put(descriptor)
        return message.array()
    }

    fun input(report: ByteArray): ByteArray = ByteBuffer.allocate(6 + report.size).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(12) // UHID_INPUT2
        .putShort(report.size.toShort())
        .put(report)
        .array()
}
