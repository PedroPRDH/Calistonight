// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** The host's switch in the quick settings. */
class HostTileService : TileService() {
    private var subscription: AutoCloseable? = null

    override fun onStartListening() {
        subscription = HostRuntime.observe { mainExecutor.execute(::render) }
    }

    override fun onStopListening() {
        subscription?.close()
        subscription = null
    }

    private fun render() {
        val tile = qsTile ?: return
        val state = HostRuntime.status.state
        val on = state == HostState.RUNNING || state == HostState.STARTING
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(
            when {
                !on -> R.string.tile_off
                HostRuntime.status.streamingTo != null -> R.string.tile_streaming
                else -> R.string.tile_on
            },
        )
        tile.updateTile()
    }

    override fun onClick() {
        val state = HostRuntime.status.state
        if (state == HostState.RUNNING || state == HostState.STARTING) {
            HostRuntime.stop(this)
        } else {
            // Starting needs the system's screen capture dialog, which only the app can show.
            unlockAndRun(::openApp)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The replacement needs Android 14.
    private fun openApp() {
        val intent = Intent()
            .setClassName(packageName, START_ACTIVITY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        /** An alias of the app's activity that only the app can open, and that starts the host. */
        const val START_ACTIVITY = "io.github.pedroprdh.calistonight.app.StartHostActivity"
    }
}
