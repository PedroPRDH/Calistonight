// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.remote

import android.annotation.SuppressLint
import android.os.IBinder
import android.os.RemoteException
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.FileDescriptor
import java.io.InterruptedIOException
import kotlin.system.exitProcess

/**
 * The privileged half of the remote control, in a shell process started by Shizuku: injects
 * events and creates virtual HID devices through `/dev/uhid`. Hidden APIs work there.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
class InputService : IInputService.Stub() {
    private val devices = HashMap<Int, FileDescriptor>()

    private val inject: (InputEvent) -> Unit by lazy {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "input") as IBinder
        val manager = Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
        val method = Class.forName("android.hardware.input.IInputManager")
            .getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        val send: (InputEvent) -> Unit = { method.invoke(manager, it, INJECT_ASYNC) }
        send
    }

    private var sizeOwner: IBinder? = null
    private var resized = false

    @Synchronized
    override fun setDisplaySize(owner: IBinder, width: Int, height: Int): Boolean {
        if (width !in 320..8192 || height !in 320..8192) return false
        if (sizeOwner != owner) {
            try {
                // A forced size outlives the app and even a restart, so never leave it behind.
                owner.linkToDeath({ resetDisplaySize() }, 0)
            } catch (e: RemoteException) {
                return false
            }
            sizeOwner = owner
        }
        resized = wm("size", "${width}x$height")
        return resized
    }

    @Synchronized
    override fun resetDisplaySize(): Boolean {
        val done = wm("size", "reset")
        if (done) resized = false
        return done
    }

    private fun wm(vararg arguments: String): Boolean = try {
        Runtime.getRuntime().exec(arrayOf("wm", *arguments)).waitFor() == 0
    } catch (e: Exception) {
        Log.w(TAG, "wm failed", e)
        false
    }

    override fun destroy() {
        if (resized) resetDisplaySize()
        exitProcess(0) // closing the descriptors removes the devices
    }

    /** False when the system refuses, as MIUI does without "USB debugging (Security settings)". */
    override fun canInject(): Boolean = try {
        // Releasing a key nobody pressed has no effect.
        val now = SystemClock.uptimeMillis()
        inject(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_UNKNOWN, 0))
        true
    } catch (e: Exception) {
        Log.w(TAG, "cannot inject input", e.cause ?: e)
        false
    }

    override fun injectKey(event: KeyEvent) = deliver(event)

    override fun injectMotion(event: MotionEvent) = deliver(event)

    private fun deliver(event: InputEvent) {
        try {
            inject(event)
        } catch (e: Exception) {
            Log.w(TAG, "input refused: ${e.cause ?: e}")
        }
    }

    @Synchronized
    override fun createDevice(id: Int, uhidCreate: ByteArray): Boolean {
        destroyDevice(id)
        return try {
            val descriptor = Os.open("/dev/uhid", OsConstants.O_RDWR, 0)
            devices[id] = descriptor
            write(descriptor, uhidCreate)
        } catch (e: ErrnoException) {
            Log.w(TAG, "cannot create a virtual device", e)
            false
        }
    }

    @Synchronized
    override fun sendReport(id: Int, uhidInput: ByteArray) {
        devices[id]?.let { write(it, uhidInput) }
    }

    @Synchronized
    override fun destroyDevice(id: Int) {
        val descriptor = devices.remove(id) ?: return
        try {
            Os.close(descriptor)
        } catch (e: ErrnoException) {
            Log.w(TAG, "cannot close a virtual device", e)
        }
    }

    private fun write(descriptor: FileDescriptor, message: ByteArray): Boolean = try {
        Os.write(descriptor, message, 0, message.size) == message.size
    } catch (e: ErrnoException) {
        Log.w(TAG, "cannot write to a virtual device", e)
        false
    } catch (e: InterruptedIOException) {
        false
    }

    private companion object {
        const val TAG = "CalistonightInput"
        const val INJECT_ASYNC = 0
    }
}
