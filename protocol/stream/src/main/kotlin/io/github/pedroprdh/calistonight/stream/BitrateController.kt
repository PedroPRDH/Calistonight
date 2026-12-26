// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

/**
 * Decides how much of the requested bitrate to use, from what the client says about losses:
 * down quickly while video is being lost, up slowly once the network has been clean for a while.
 * Used from one thread. Times are in nanoseconds.
 */
internal class BitrateController(private val startedAt: Long) {
    var percent = 100
        private set

    private var windowStart = startedAt
    private var framesBefore = 0
    private var cleanSince = startedAt
    private val repaired = HashSet<Int>()
    private var lost = false

    /** A frame arrived with packets missing that error correction filled in. */
    fun onRepairedFrame(frameIndex: Int) {
        repaired.add(frameIndex)
    }

    /** A frame could not be shown. */
    fun onLostFrame() {
        lost = true
    }

    /**
     * To be called often with the frames sent so far.
     * @return the new percentage when it changes, otherwise null.
     */
    fun update(now: Long, framesSent: Int): Int? {
        if (now - windowStart < WINDOW) return null
        val frames = framesSent - framesBefore
        // While a stream starts the client asks for key frames with nothing wrong with the network.
        val settling = now - startedAt < SETTLING
        val manyRepaired = repaired.size >= 3 && repaired.size * 100 >= frames * REPAIRED_PERCENT
        val wanted = when {
            settling -> percent
            lost -> percent * 3 / 4
            manyRepaired -> percent * 9 / 10
            repaired.size * 100 > frames * TOLERATED_PERCENT -> percent
            now - cleanSince >= RECOVERY -> percent + maxOf(5, percent / 10)
            else -> percent
        }.coerceIn(MINIMUM, 100)
        val troubled = !settling && (lost || repaired.size * 100 > frames * TOLERATED_PERCENT)
        if (troubled || wanted != percent) cleanSince = now

        windowStart = now
        framesBefore = framesSent
        repaired.clear()
        lost = false
        if (wanted == percent) return null
        percent = wanted
        return wanted
    }

    private companion object {
        const val WINDOW = 2_000_000_000L
        const val SETTLING = 5_000_000_000L
        const val RECOVERY = 10_000_000_000L
        const val MINIMUM = 25
        const val REPAIRED_PERCENT = 15
        const val TOLERATED_PERCENT = 5
    }
}
