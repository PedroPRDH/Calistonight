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
    /**
     * Clients may use HEVC, which looks better at the same bitrate. Off unless asked for:
     * on some receivers the picture stays black or frozen.
     */
    val hevc: Boolean = false,
    /** Video travels encrypted to clients that can decrypt it. */
    val encrypt: Boolean = true,
    /** Less bitrate while the network is losing video. */
    val adaptiveBitrate: Boolean = true,
    /** Fewer frames and less bitrate while the device is hot. */
    val coolDown: Boolean = true,
    /** Figures about the stream, on screen and in the notification. */
    val showInfo: Boolean = false,
    /** Quality over responsiveness, for watching films and videos. */
    val media: Boolean = false,
    /** This device's screen at minimum brightness while streaming. Needs to draw over other apps. */
    val dim: Boolean = false,
) {
    fun save(context: Context) {
        preferences(context).edit()
            .putInt(HEIGHT, maxHeight)
            .putInt(FPS, maxFps)
            .putInt(MBPS, maxMbps)
            .putString(PICTURE, picture.name)
            .putBoolean(HEVC, hevc)
            .putBoolean(ENCRYPT, encrypt)
            .putBoolean(ADAPTIVE, adaptiveBitrate)
            .putBoolean(COOL_DOWN, coolDown)
            .putBoolean(INFO, showInfo)
            .putBoolean(MEDIA, media)
            .putBoolean(DIM, dim)
            .apply()
    }

    companion object {
        private const val HEIGHT = "maxHeight"
        private const val FPS = "maxFps"
        private const val MBPS = "maxMbps"
        private const val PICTURE = "picture"
        // A new key: what was saved under the old one was the old default, not a choice.
        private const val HEVC = "hevcExperimental"
        private const val ENCRYPT = "encrypt"
        private const val ADAPTIVE = "adaptiveBitrate"
        private const val COOL_DOWN = "coolDown"
        private const val INFO = "showInfo"
        private const val MEDIA = "media"
        private const val DIM = "dim"

        fun load(context: Context): VideoSettings = preferences(context).let {
            VideoSettings(
                maxHeight = it.getInt(HEIGHT, 0),
                maxFps = it.getInt(FPS, 0),
                maxMbps = it.getInt(MBPS, 0),
                picture = PictureMode.entries.find { mode -> mode.name == it.getString(PICTURE, null) }
                    ?: PictureMode.FIT,
                hevc = it.getBoolean(HEVC, false),
                encrypt = it.getBoolean(ENCRYPT, true),
                adaptiveBitrate = it.getBoolean(ADAPTIVE, true),
                coolDown = it.getBoolean(COOL_DOWN, true),
                showInfo = it.getBoolean(INFO, false),
                media = it.getBoolean(MEDIA, false),
                dim = it.getBoolean(DIM, false),
            )
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("video", Context.MODE_PRIVATE)
    }
}
