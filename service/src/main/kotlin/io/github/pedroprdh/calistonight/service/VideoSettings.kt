// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.content.Context

/** The most the host will stream, whatever the client asks. Zero means no ceiling. */
data class VideoSettings(val maxHeight: Int = 0, val maxFps: Int = 0, val maxMbps: Int = 0) {
    fun save(context: Context) {
        preferences(context).edit()
            .putInt(HEIGHT, maxHeight)
            .putInt(FPS, maxFps)
            .putInt(MBPS, maxMbps)
            .apply()
    }

    companion object {
        private const val HEIGHT = "maxHeight"
        private const val FPS = "maxFps"
        private const val MBPS = "maxMbps"

        fun load(context: Context): VideoSettings = preferences(context).let {
            VideoSettings(it.getInt(HEIGHT, 0), it.getInt(FPS, 0), it.getInt(MBPS, 0))
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("video", Context.MODE_PRIVATE)
    }
}
