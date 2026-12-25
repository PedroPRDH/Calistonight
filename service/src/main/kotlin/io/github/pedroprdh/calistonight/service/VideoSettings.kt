// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.content.Context
import io.github.pedroprdh.calistonight.input.PictureMode

/**
 * How the host streams: how the screen goes into the picture, and the most it will send
 * whatever the client asks (zero means no ceiling).
 */
data class VideoSettings(
    val maxHeight: Int = 0,
    val maxFps: Int = 0,
    val maxMbps: Int = 0,
    val picture: PictureMode = PictureMode.FIT,
    /** Clients may use HEVC, which looks better at the same bitrate. */
    val hevc: Boolean = true,
) {
    fun save(context: Context) {
        preferences(context).edit()
            .putInt(HEIGHT, maxHeight)
            .putInt(FPS, maxFps)
            .putInt(MBPS, maxMbps)
            .putString(PICTURE, picture.name)
            .putBoolean(HEVC, hevc)
            .apply()
    }

    companion object {
        private const val HEIGHT = "maxHeight"
        private const val FPS = "maxFps"
        private const val MBPS = "maxMbps"
        private const val PICTURE = "picture"
        private const val HEVC = "hevc"

        fun load(context: Context): VideoSettings = preferences(context).let {
            val picture = PictureMode.entries.find { mode -> mode.name == it.getString(PICTURE, null) }
            VideoSettings(it.getInt(HEIGHT, 0), it.getInt(FPS, 0), it.getInt(MBPS, 0), picture ?: PictureMode.FIT, it.getBoolean(HEVC, true))
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("video", Context.MODE_PRIVATE)
    }
}
