// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.media

import android.media.MediaCodecList
import android.media.MediaFormat

/** Which video formats this device encodes in hardware, for the diagnostic report. */
fun hardwareVideoEncoders(): String {
    val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { it.isEncoder && it.isHardwareAccelerated }
    return listOf(
        "H.264" to MediaFormat.MIMETYPE_VIDEO_AVC,
        "HEVC" to MediaFormat.MIMETYPE_VIDEO_HEVC,
        "AV1" to MediaFormat.MIMETYPE_VIDEO_AV1,
    ).joinToString("; ") { (name, mime) ->
        val found = encoders.filter { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
        "$name ${found.joinToString { it.name }.ifEmpty { "none" }}"
    }
}
