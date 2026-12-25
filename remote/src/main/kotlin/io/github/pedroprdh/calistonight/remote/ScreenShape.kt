// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.remote

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Binder
import android.os.RemoteException
import android.util.Log
import android.view.Display
import io.github.pedroprdh.calistonight.input.shapedScreenSize

/**
 * Gives the screen the shape of the stream through Shizuku, as `wm size` does. Android keeps
 * a forced size across restarts, so it is also noted down and undone after a crash.
 */
object ScreenShape {
    private const val TAG = "Calistonight"
    private const val FORCED = "forced"

    /** Lets the input service see the app's process die. */
    private val alive = Binder()

    @Volatile private var active = false

    fun match(context: Context, streamWidth: Int, streamHeight: Int): Boolean {
        val service = ShizukuLink.service ?: return false
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val panel = display.mode
        val (width, height) = shapedScreenSize(panel.physicalWidth, panel.physicalHeight, streamWidth, streamHeight)
        // Written first: a crash right after resizing must still be undone.
        note(context, true)
        active = true
        val done = try {
            service.setDisplaySize(alive, width, height)
        } catch (e: RemoteException) {
            Log.w(TAG, "cannot resize the screen", e)
            false
        }
        if (!done) restore(context)
        return done
    }

    fun restore(context: Context) {
        active = false
        val service = ShizukuLink.service ?: return
        try {
            if (service.resetDisplaySize()) note(context, false)
        } catch (e: RemoteException) {
            Log.w(TAG, "cannot restore the screen size", e)
        }
    }

    /** Undoes a resize that an earlier run of the app could not. */
    internal fun restoreLeftover(context: Context) {
        if (!active && preferences(context).getBoolean(FORCED, false)) restore(context)
    }

    private fun note(context: Context, forced: Boolean) {
        preferences(context).edit().putBoolean(FORCED, forced).commit()
    }

    private fun preferences(context: Context) = context.getSharedPreferences("screen", Context.MODE_PRIVATE)
}
