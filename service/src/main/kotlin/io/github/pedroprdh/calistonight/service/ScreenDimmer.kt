// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast

/**
 * Takes the screen to minimum brightness while streaming, with an empty window that asks for it.
 * The panel stays on, so the capture goes on; the brightness the user saved is not touched and
 * comes back by itself if the app dies. MoonCast showed the idea (GPL-3.0); no code was copied.
 *
 * Dimmed, the window covers the screen, so that a touch only brings the light back. Bright, it
 * shrinks to one pixel that is told about touches elsewhere and leaves them alone.
 *
 * Main thread only.
 */
internal class ScreenDimmer(private val context: Context, private val log: (String) -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private val dim = Runnable { show(dimmed = true) }

    @SuppressLint("ClickableViewAccessibility") // There is nothing on the window to read out.
    fun start() {
        if (view != null) return
        if (!Settings.canDrawOverlays(context)) {
            log("dimming: not allowed to show over other apps")
            return
        }
        val window = View(context)
        window.setOnTouchListener { _, event ->
            // A touch on the window while dimmed, or anywhere else while bright.
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_OUTSIDE -> wake()
            }
            true
        }
        try {
            windows.addView(window, params(dimmed = false))
        } catch (e: RuntimeException) {
            log("dimming: the system refused the window: $e")
            return
        }
        view = window
        log("dimming: on")
        Toast.makeText(context, R.string.dim_soon, Toast.LENGTH_LONG).show()
        handler.postDelayed(dim, FIRST_MILLIS)
    }

    fun stop() {
        handler.removeCallbacks(dim)
        val window = view ?: return
        view = null
        try {
            windows.removeViewImmediate(window)
        } catch (e: RuntimeException) {
            log("dimming: cannot remove the window: $e")
        }
        log("dimming: off")
    }

    private fun wake() {
        if (view == null) return
        handler.removeCallbacks(dim)
        show(dimmed = false)
        handler.postDelayed(dim, IDLE_MILLIS)
    }

    private fun show(dimmed: Boolean) {
        val window = view ?: return
        try {
            windows.updateViewLayout(window, params(dimmed))
        } catch (e: RuntimeException) {
            log("dimming: cannot change the window: $e")
        }
    }

    private fun params(dimmed: Boolean): WindowManager.LayoutParams {
        val size = if (dimmed) WindowManager.LayoutParams.MATCH_PARENT else 1
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!dimmed) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP or Gravity.START
        params.screenBrightness =
            if (dimmed) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
            else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Also under the system bars and the camera cutout.
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        return params
    }

    private companion object {
        /** Time to see that it started before the screen goes dark. */
        const val FIRST_MILLIS = 5_000L

        /** Bright again for this long after the last touch. */
        const val IDLE_MILLIS = 15_000L
    }
}
