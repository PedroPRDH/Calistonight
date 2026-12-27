// SPDX-License-Identifier: GPL-3.0-only
// Level limits from the tables of the H.264 and H.265 specifications. The frame processing
// latency field follows Sunshine's stream.cpp.
package io.github.pedroprdh.calistonight.stream

/**
 * The lowest H.264 High profile level that holds this stream, as level_idc (42 is level 4.2).
 * Decoders may refuse, or buffer more frames for, a higher level than the picture needs.
 */
fun h264Level(width: Int, height: Int, fps: Int, kbps: Int): Int {
    val blocks = ((width + 15) / 16).toLong() * ((height + 15) / 16)
    return H264_LEVELS.firstOrNull {
        blocks <= it.frame && blocks * fps <= it.perSecond && kbps <= it.kbps
    }?.level ?: H264_LEVELS.last().level
}

/** The same for HEVC Main profile, Main tier; ten times the level (41 is level 4.1). */
fun hevcLevel(width: Int, height: Int, fps: Int, kbps: Int): Int {
    val samples = width.toLong() * height
    return HEVC_LEVELS.firstOrNull {
        samples <= it.frame && samples * fps <= it.perSecond && kbps <= it.kbps
    }?.level ?: HEVC_LEVELS.last().level
}

private class Level(val level: Int, val frame: Long, val perSecond: Long, val kbps: Int)

private val H264_LEVELS = listOf(
    Level(31, 3_600, 108_000, 17_500),
    Level(32, 5_120, 216_000, 25_000),
    Level(40, 8_192, 245_760, 25_000),
    Level(41, 8_192, 245_760, 62_500),
    Level(42, 8_704, 522_240, 62_500),
    Level(50, 22_080, 589_824, 168_750),
    Level(51, 36_864, 983_040, 300_000),
    Level(52, 36_864, 2_073_600, 300_000),
)

private val HEVC_LEVELS = listOf(
    Level(31, 983_040, 33_177_600, 10_000),
    Level(40, 2_228_224, 66_846_720, 12_000),
    Level(41, 2_228_224, 133_693_440, 20_000),
    Level(50, 8_912_896, 267_386_880, 25_000),
    Level(51, 8_912_896, 534_773_760, 40_000),
    Level(52, 8_912_896, 1_069_547_520, 60_000),
    Level(60, 35_651_584, 1_069_547_520, 60_000),
)

/** Profile and level a stream's parameter sets declare, in words, or null if not found. */
fun declaredProfile(codec: VideoCodec, config: ByteArray): String? {
    var start = 0
    while (start + 3 < config.size) {
        if (config[start] != 0.toByte() || config[start + 1] != 0.toByte() || config[start + 2] != 1.toByte()) {
            start++
            continue
        }
        val header = config[start + 3].toInt()
        if (codec == VideoCodec.H264 && header and 0x1f == 7) {
            val sps = unescape(config, start + 4, 3)
            if (sps.size < 3) return null
            val profile = when (val idc = sps[0].toInt() and 0xFF) {
                66 -> "Baseline"
                77 -> "Main"
                100 -> "High"
                else -> "$idc"
            }
            return "profile $profile, level ${levelName(sps[2].toInt() and 0xFF)}"
        }
        if (codec == VideoCodec.HEVC && header shr 1 and 0x3f == 33) {
            // One byte of ids, then profile_tier_level: profile, 4 + 6 bytes of flags, level.
            val sps = unescape(config, start + 5, 13)
            if (sps.size < 13) return null
            val profile = when (val idc = sps[1].toInt() and 0x1f) {
                1 -> "Main"
                2 -> "Main 10"
                else -> "$idc"
            }
            val tier = if (sps[1].toInt() and 0x20 != 0) "High" else "Main"
            // level_idc is thirty times the level.
            return "profile $profile, $tier tier, level ${levelName((sps[12].toInt() and 0xFF) / 3)}"
        }
        start += 3
    }
    return null
}

private fun levelName(tenTimes: Int) = "${tenTimes / 10}.${tenTimes % 10}"

/** Up to [count] bytes from [from], without the 03 that keeps start codes out of a NAL unit. */
private fun unescape(data: ByteArray, from: Int, count: Int): ByteArray {
    val bytes = ByteArray(count)
    var size = 0
    var zeros = 0
    var i = from
    while (size < count && i < data.size) {
        val byte = data[i++]
        if (zeros >= 2 && byte == 3.toByte()) {
            zeros = 0
            continue
        }
        zeros = if (byte == 0.toByte()) zeros + 1 else 0
        bytes[size++] = byte
    }
    return bytes.copyOf(size)
}

/**
 * Time from capturing a frame to sending it, in the tenths of a millisecond Moonlight shows as
 * host processing latency. 0, meaning unknown, if the two clocks cannot be compared.
 */
internal fun hostLatency(nowUs: Long, capturedUs: Long): Int {
    val elapsed = nowUs - capturedUs
    return if (elapsed in 100..500_000) (elapsed / 100).toInt() else 0
}
