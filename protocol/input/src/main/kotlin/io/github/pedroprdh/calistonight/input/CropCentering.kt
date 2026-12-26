// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.input

import kotlin.math.abs

/**
 * Where to centre the crop on a screen with a camera cutout. Some apps draw across the whole
 * screen; others (web browsers, many video players) keep out of the cutout and centre in what
 * is left. Only the black at both ends of the picture tells which one is on screen.
 */
object CropCentering {
    /**
     * All in screen pixels along the axis being cut; "before" is left or top.
     *
     * @param blackBefore how much of the start of the screen is black, [blackAfter] of the end.
     * @param insetBefore how much of the start the cutout takes, [insetAfter] of the end.
     * @return how far from the middle of the screen the crop belongs, or null if the picture
     * does not say, as with a dark scene.
     */
    fun shift(blackBefore: Int, blackAfter: Int, insetBefore: Int, insetAfter: Int, length: Int): Int? {
        if (blackBefore + blackAfter > length * 3 / 5) return null
        val clearOfCutout = (insetBefore - insetAfter) / 2
        val measured = (blackBefore - blackAfter) / 2
        val slack = maxOf(abs(clearOfCutout) / 3, length * 6 / 1000)
        return when {
            abs(measured - clearOfCutout) <= slack -> clearOfCutout
            abs(measured) <= slack -> 0
            else -> null
        }
    }
}
