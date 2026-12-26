// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

/** The types of the NAL units in the first [length] bytes of an Annex B stream, in order. */
fun nalTypes(codec: VideoCodec, data: ByteArray, length: Int = data.size): List<Int> {
    val types = mutableListOf<Int>()
    var i = 0
    while (i + 3 < length) {
        if (data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte()) {
            val header = data[i + 3].toInt()
            types += if (codec == VideoCodec.H264) header and 0x1f else header shr 1 and 0x3f
            i += 4
        } else {
            i++
        }
    }
    return types
}
