// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.input

/** What a Moonlight client can do to the host. Positions on the picture go from 0 to 1. */
sealed interface RemoteEvent {
    data class MouseMove(val dx: Int, val dy: Int) : RemoteEvent

    /** An absolute position inside a surface of [width] × [height]. */
    data class MousePosition(val x: Int, val y: Int, val width: Int, val height: Int) : RemoteEvent

    /** [button]: 1 left, 2 middle, 3 right, 4 back, 5 forward. */
    data class MouseButton(val button: Int, val pressed: Boolean) : RemoteEvent

    /** [amount] is 120 per wheel notch, positive up or right. */
    data class Scroll(val amount: Int, val horizontal: Boolean) : RemoteEvent

    /** [code] is a Windows virtual key code; [modifiers]: 1 shift, 2 control, 4 alt, 8 meta. */
    data class Key(val code: Int, val pressed: Boolean, val modifiers: Int) : RemoteEvent

    data class Text(val text: String) : RemoteEvent

    data class Touch(
        val action: TouchAction,
        val pointerId: Int,
        val x: Float,
        val y: Float,
        val pressure: Float,
    ) : RemoteEvent

    /**
     * The whole state of one gamepad. [activeMask] has a bit per connected gamepad; sticks are
     * -32768..32767 with up positive, triggers 0..255. [buttons] uses the GameStream flags.
     */
    data class Gamepad(
        val index: Int,
        val activeMask: Int,
        val buttons: Int,
        val leftTrigger: Int,
        val rightTrigger: Int,
        val leftX: Int,
        val leftY: Int,
        val rightX: Int,
        val rightY: Int,
    ) : RemoteEvent
}

enum class TouchAction { DOWN, MOVE, UP, CANCEL, CANCEL_ALL }

/** Carries out the events of a stream. All calls come from one thread. */
interface InputSink {
    /** The client's picture is [streamWidth] × [streamHeight]. */
    fun startSession(streamWidth: Int, streamHeight: Int) = Unit

    fun onEvent(event: RemoteEvent)

    /** Releases whatever the client left pressed. */
    fun endSession() = Unit

    /** For hosts that cannot be controlled. */
    object None : InputSink {
        override fun onEvent(event: RemoteEvent) = Unit
    }
}
