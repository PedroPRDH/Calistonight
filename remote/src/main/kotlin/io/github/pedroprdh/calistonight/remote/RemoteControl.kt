// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.remote

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import io.github.pedroprdh.calistonight.input.HidGamepad
import io.github.pedroprdh.calistonight.input.HidMouse
import io.github.pedroprdh.calistonight.input.InputSink
import io.github.pedroprdh.calistonight.input.KeyMap
import io.github.pedroprdh.calistonight.input.PictureMode
import io.github.pedroprdh.calistonight.input.RemoteEvent
import io.github.pedroprdh.calistonight.input.ScreenMapping
import io.github.pedroprdh.calistonight.input.TouchAction
import io.github.pedroprdh.calistonight.input.Uhid

/**
 * Carries out a client's input on this device.
 *
 * Touches and keys are injected. Relative mouse movement and gamepads go through virtual HID
 * devices, so Android shows a pointer and games see a real controller. A client in absolute
 * mouse mode has no use for a second pointer: its left button touches the screen instead.
 */
class RemoteControl(
    context: Context,
    /** Where a cropped picture is centred, from the middle of the screen. */
    private val cropShift: () -> Pair<Int, Int>,
    private val picture: () -> PictureMode,
) : InputSink {
    private class Finger(val id: Int, var x: Float, var y: Float, var pressure: Float, val stylus: Boolean)

    private val displays = context.getSystemService(DisplayManager::class.java)
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val keyboard = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)

    private var mode = PictureMode.FIT
    private var streamWidth = 1920
    private var streamHeight = 1080

    /** Keyed by the client's pointer number, in the order they touched. */
    private val fingers = LinkedHashMap<Int, Finger>()
    private var touchDownTime = 0L
    private val keys = HashMap<Int, Long>() // Android key code to down time
    private val devices = HashSet<Int>()
    private var mouseButtons = 0
    private var wheel = 0
    private var pan = 0

    // Where an absolute-mode pointer is, in screen pixels.
    private var absolute = false
    private var pointerX = 0f
    private var pointerY = 0f

    override fun startSession(streamWidth: Int, streamHeight: Int) {
        this.streamWidth = streamWidth
        this.streamHeight = streamHeight
        mode = picture()
        absolute = false
    }

    override fun onEvent(event: RemoteEvent) = withService { service ->
        when (event) {
            is RemoteEvent.MouseMove -> {
                absolute = false
                mouseReport(service, dx = event.dx, dy = event.dy)
            }
            is RemoteEvent.MousePosition -> moveTo(service, event)
            is RemoteEvent.MouseButton -> button(service, event)
            is RemoteEvent.Scroll -> scroll(service, event)
            is RemoteEvent.Key -> key(service, event)
            is RemoteEvent.Text -> text(service, event.text)
            is RemoteEvent.Touch -> touch(service, event)
            is RemoteEvent.Gamepad -> gamepad(service, event)
        }
    }

    override fun endSession() {
        withService { service ->
            keys.keys.toList().forEach { sendKey(service, it, pressed = false, meta = 0) }
            cancelTouches(service)
            devices.toList().forEach { service.destroyDevice(it) }
        }
        keys.clear()
        fingers.clear()
        devices.clear()
        mouseButtons = 0
        wheel = 0
        pan = 0
    }

    private inline fun withService(action: (IInputService) -> Unit) {
        val service = ShizukuLink.service ?: return
        try {
            action(service)
        } catch (e: RemoteException) {
            Log.w(TAG, "the input service is gone", e)
            devices.clear()
        }
    }

    // ---- Mouse ----

    private fun device(service: IInputService, id: Int, name: String, descriptor: ByteArray): Boolean {
        if (id in devices) return true
        if (!service.createDevice(id, Uhid.create(name, descriptor))) return false
        devices.add(id)
        return true
    }

    private fun mouseReport(service: IInputService, dx: Int = 0, dy: Int = 0, wheel: Int = 0, pan: Int = 0) {
        if (!device(service, MOUSE, "Calistonight mouse", HidMouse.DESCRIPTOR)) return
        service.sendReport(MOUSE, Uhid.input(HidMouse.report(mouseButtons, dx, dy, wheel, pan)))
    }

    private fun mapping(): ScreenMapping {
        val size = Point()
        // The whole panel in its current rotation, which is what injected positions refer to.
        @Suppress("DEPRECATION")
        displays.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        val (shiftX, shiftY) = if (mode == PictureMode.CROP) cropShift() else 0 to 0
        return ScreenMapping(streamWidth, streamHeight, size.x, size.y, mode, shiftX, shiftY)
    }

    private fun moveTo(service: IInputService, event: RemoteEvent.MousePosition) {
        absolute = true
        val mapping = mapping()
        pointerX = mapping.x(event.x.toFloat() / event.width.coerceAtLeast(1))
        pointerY = mapping.y(event.y.toFloat() / event.height.coerceAtLeast(1))
        val finger = fingers[MOUSE_FINGER]
        if (finger != null) {
            finger.x = pointerX
            finger.y = pointerY
            sendTouch(service, MotionEvent.ACTION_MOVE)
        } else {
            sendMouseMotion(service, MotionEvent.ACTION_HOVER_MOVE, 0f, 0f)
        }
    }

    private fun button(service: IInputService, event: RemoteEvent.MouseButton) {
        if (absolute) {
            when (event.button) {
                1 -> {
                    val action = if (event.pressed) TouchAction.DOWN else TouchAction.UP
                    finger(service, action, MOUSE_FINGER, pointerX, pointerY, 1f, stylus = false)
                }
                3 -> sendKey(service, KeyEvent.KEYCODE_BACK, event.pressed, meta = 0)
            }
            return
        }
        val bit = HidMouse.buttonBit(event.button)
        mouseButtons = if (event.pressed) mouseButtons or bit else mouseButtons and bit.inv()
        mouseReport(service)
    }

    private fun scroll(service: IInputService, event: RemoteEvent.Scroll) {
        if (absolute) {
            val notches = event.amount / 120f
            sendMouseMotion(
                service,
                MotionEvent.ACTION_SCROLL,
                if (event.horizontal) notches else 0f,
                if (event.horizontal) 0f else notches,
            )
            return
        }
        // Fine scrolling is added up until it makes a whole notch.
        if (event.horizontal) pan += event.amount else wheel += event.amount
        val x = pan / 120
        val y = wheel / 120
        if (x == 0 && y == 0) return
        pan -= x * 120
        wheel -= y * 120
        mouseReport(service, wheel = y, pan = x)
    }

    private fun sendMouseMotion(service: IInputService, action: Int, horizontal: Float, vertical: Float) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coordinates = MotionEvent.PointerCoords().apply {
            x = pointerX
            y = pointerY
            setAxisValue(MotionEvent.AXIS_HSCROLL, horizontal)
            setAxisValue(MotionEvent.AXIS_VSCROLL, vertical)
        }
        val motion = MotionEvent.obtain(
            now, now, action, 1, arrayOf(properties), arrayOf(coordinates),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
        service.injectMotion(motion)
        motion.recycle()
    }

    // ---- Touch ----

    private fun touch(service: IInputService, event: RemoteEvent.Touch) {
        val mapping = mapping()
        finger(
            service,
            event.action,
            event.pointerId,
            mapping.x(event.x),
            mapping.y(event.y),
            event.pressure,
            stylus = event.pointerId == PEN_POINTER,
        )
    }

    private fun finger(
        service: IInputService,
        action: TouchAction,
        pointer: Int,
        x: Float,
        y: Float,
        pressure: Float,
        stylus: Boolean,
    ) {
        val known = fingers[pointer]
        when (action) {
            TouchAction.CANCEL, TouchAction.CANCEL_ALL -> cancelTouches(service)
            TouchAction.DOWN, TouchAction.MOVE -> {
                if (known != null) {
                    known.x = x
                    known.y = y
                    if (pressure > 0f) known.pressure = pressure
                    sendTouch(service, MotionEvent.ACTION_MOVE)
                    return
                }
                if (action == TouchAction.MOVE || fingers.size >= MAX_FINGERS) return
                val id = (0 until MAX_FINGERS).first { id -> fingers.values.none { it.id == id } }
                fingers[pointer] = Finger(id, x, y, if (pressure > 0f) pressure else 1f, stylus)
                if (fingers.size == 1) {
                    touchDownTime = SystemClock.uptimeMillis()
                    sendTouch(service, MotionEvent.ACTION_DOWN)
                } else {
                    val index = (fingers.size - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
                    sendTouch(service, MotionEvent.ACTION_POINTER_DOWN or index)
                }
            }
            TouchAction.UP -> {
                if (known == null) return
                known.x = x
                known.y = y
                val index = fingers.keys.indexOf(pointer) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
                sendTouch(
                    service,
                    if (fingers.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or index,
                )
                fingers.remove(pointer)
            }
        }
    }

    private fun cancelTouches(service: IInputService) {
        if (fingers.isEmpty()) return
        sendTouch(service, MotionEvent.ACTION_CANCEL)
        fingers.clear()
    }

    private fun sendTouch(service: IInputService, action: Int) {
        val all = fingers.values.toList()
        val properties = Array(all.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = all[i].id
                toolType = if (all[i].stylus) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coordinates = Array(all.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = all[i].x
                y = all[i].y
                pressure = all[i].pressure
                size = 1f
            }
        }
        val motion = MotionEvent.obtain(
            touchDownTime, SystemClock.uptimeMillis(), action, all.size, properties, coordinates,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        service.injectMotion(motion)
        motion.recycle()
    }

    // ---- Keyboard ----

    private fun key(service: IInputService, event: RemoteEvent.Key) {
        val code = KeyMap.androidKeyCode(event.code) ?: return
        var meta = 0
        if (event.modifiers and 1 != 0) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (event.modifiers and 2 != 0) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (event.modifiers and 4 != 0) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (event.modifiers and 8 != 0) meta = meta or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        sendKey(service, code, event.pressed, meta)
    }

    private fun sendKey(service: IInputService, code: Int, pressed: Boolean, meta: Int) {
        val now = SystemClock.uptimeMillis()
        val downTime = if (pressed) keys.getOrPut(code) { now } else keys.remove(code) ?: now
        val action = if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        service.injectKey(
            KeyEvent(
                downTime, now, action, code, 0, meta,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
            ),
        )
    }

    /** Types [text]; what the virtual keyboard has no keys for, such as ñ, is pasted. */
    private fun text(service: IInputService, text: String) {
        val events = keyboard.getEvents(text.toCharArray())
        if (events != null) {
            events.forEach { service.injectKey(it) }
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("Moonlight", text))
        sendKey(service, KeyEvent.KEYCODE_PASTE, pressed = true, meta = 0)
        sendKey(service, KeyEvent.KEYCODE_PASTE, pressed = false, meta = 0)
    }

    // ---- Gamepads ----

    private fun gamepad(service: IInputService, event: RemoteEvent.Gamepad) {
        for (index in 0 until MAX_GAMEPADS) {
            val id = GAMEPAD + index
            if (event.activeMask and (1 shl index) == 0 && devices.remove(id)) service.destroyDevice(id)
        }
        if (event.index !in 0 until MAX_GAMEPADS || event.activeMask and (1 shl event.index) == 0) return
        val id = GAMEPAD + event.index
        if (!device(service, id, "Calistonight gamepad ${event.index + 1}", HidGamepad.DESCRIPTOR)) return
        service.sendReport(id, Uhid.input(HidGamepad.report(event)))
    }

    private companion object {
        const val TAG = "Calistonight"
        const val MOUSE = 0
        const val GAMEPAD = 10
        const val MAX_GAMEPADS = 4
        const val MAX_FINGERS = 10
        const val PEN_POINTER = -2
        const val MOUSE_FINGER = -1
    }
}
