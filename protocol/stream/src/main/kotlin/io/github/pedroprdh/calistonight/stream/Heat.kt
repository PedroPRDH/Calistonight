// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

/** How hot the host is, and what a stream should then keep to. Zero frames means no ceiling. */
enum class Heat(val maxFps: Int, val bitratePercent: Int) {
    NORMAL(0, 100),
    HOT(30, 60),
    CRITICAL(30, 40),
}

/**
 * Turns the thermal status of the device into a [Heat]: up at once, and down only once it
 * has stayed cooler for [cooldownNanos], so the picture does not keep switching.
 */
class HeatGovernor(private val cooldownNanos: Long = 60_000_000_000L) {
    var heat = Heat.NORMAL
        private set

    private var coolerSince: Long? = null

    /**
     * To be called when the status changes, and again after [waitNanos].
     * @param status as Android's PowerManager reports it: 3 is severe, 4 and up critical.
     * @return whether [heat] changed.
     */
    fun update(status: Int, now: Long): Boolean {
        val wanted = when {
            status >= 4 -> Heat.CRITICAL
            status == 3 -> Heat.HOT
            else -> Heat.NORMAL
        }
        if (wanted < heat) {
            val since = coolerSince ?: now.also { coolerSince = it }
            if (now - since < cooldownNanos) return false
        }
        coolerSince = null
        if (wanted == heat) return false
        heat = wanted
        return true
    }

    /** How long until [update] could lower [heat] with the same status; null if it will not. */
    fun waitNanos(now: Long): Long? = coolerSince?.let { maxOf(0L, it + cooldownNanos - now) }
}
