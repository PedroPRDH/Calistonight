// SPDX-License-Identifier: GPL-3.0-only
// Packet layouts from Input.h of moonlight-common-c (GPL-3.0).
package io.github.pedroprdh.calistonight.input

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads the input packets of the control channel. */
object InputParser {
    /** @return null for packets this host ignores or cannot read. */
    fun parse(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): RemoteEvent? {
        if (length < HEADER || offset < 0 || offset + length > data.size) return null
        val packet = ByteBuffer.wrap(data, offset, length).slice()
        // Big-endian size of what follows it, then a little-endian type.
        val size = packet.order(ByteOrder.BIG_ENDIAN).getInt()
        val type = packet.order(ByteOrder.LITTLE_ENDIAN).getInt()
        if (size < 4 || size > length - 4) return null
        val body = size - 4
        fun big(at: Int) = packet.order(ByteOrder.BIG_ENDIAN).getShort(HEADER + at).toInt()
        fun little(at: Int) = packet.order(ByteOrder.LITTLE_ENDIAN).getShort(HEADER + at).toInt()
        fun byte(at: Int) = packet.get(HEADER + at).toInt() and 0xFF
        fun float(at: Int) = packet.order(ByteOrder.LITTLE_ENDIAN).getFloat(HEADER + at)

        return when (type) {
            0x07 -> if (body < 4) null else RemoteEvent.MouseMove(big(0), big(2))
            0x05 -> if (body < 10) null else RemoteEvent.MousePosition(big(0), big(2), big(6), big(8))
            0x08, 0x09 -> if (body < 1) null else RemoteEvent.MouseButton(byte(0), type == 0x08)
            0x0A -> if (body < 2) null else RemoteEvent.Scroll(big(0), horizontal = false)
            0x55000001 -> if (body < 2) null else RemoteEvent.Scroll(big(0), horizontal = true)
            // The high byte of the key code is a marker some clients set.
            0x03, 0x04 -> if (body < 4) null else {
                RemoteEvent.Key(little(1) and 0xFF, type == 0x03, byte(3))
            }
            0x17 -> {
                val bytes = ByteArray(body)
                for (i in bytes.indices) bytes[i] = packet.get(HEADER + i)
                RemoteEvent.Text(String(bytes, Charsets.UTF_8))
            }
            // Touch and pen share the layout of the position.
            0x55000002 -> if (body < 20) null else {
                touch(byte(0), packet.order(ByteOrder.LITTLE_ENDIAN).getInt(HEADER + 4), float(8), float(12), float(16))
            }
            0x55000003 -> if (body < 16) null else {
                touch(byte(0), PEN_POINTER, float(4), float(8), float(12))
            }
            0x0C -> if (body < 22) null else {
                RemoteEvent.Gamepad(
                    index = little(2),
                    activeMask = little(4) and 0xFFFF,
                    // The second half of the flags follows a constant at the end.
                    buttons = (little(8) and 0xFFFF) or
                        (if (body >= 24) (little(22) and 0xFFFF) shl 16 else 0),
                    leftTrigger = byte(10),
                    rightTrigger = byte(11),
                    leftX = little(12),
                    leftY = little(14),
                    rightX = little(16),
                    rightY = little(18),
                )
            }
            else -> null
        }
    }

    private fun touch(event: Int, pointerId: Int, x: Float, y: Float, pressure: Float): RemoteEvent? {
        val action = when (event) {
            0x01 -> TouchAction.DOWN
            0x02 -> TouchAction.UP
            0x03 -> TouchAction.MOVE
            0x04 -> TouchAction.CANCEL
            0x07 -> TouchAction.CANCEL_ALL
            else -> return null // hovering
        }
        if (!x.isFinite() || !y.isFinite() || !pressure.isFinite()) return null
        return RemoteEvent.Touch(action, pointerId, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), pressure.coerceIn(0f, 1f))
    }

    private const val HEADER = 8
    private const val PEN_POINTER = -2
}
