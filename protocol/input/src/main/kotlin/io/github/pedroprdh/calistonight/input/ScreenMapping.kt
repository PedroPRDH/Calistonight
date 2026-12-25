// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.input

/**
 * Where a point of the streamed picture falls on the screen. The picture shows the screen
 * scaled to fit, with black bars when their shapes differ.
 */
class ScreenMapping(
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val screenWidth: Int,
    private val screenHeight: Int,
) {
    private val scale = minOf(streamWidth.toFloat() / screenWidth, streamHeight.toFloat() / screenHeight)
    private val left = (streamWidth - screenWidth * scale) / 2
    private val top = (streamHeight - screenHeight * scale) / 2

    /** [x] and [y] go from 0 to 1 across the picture; points on the bars stick to the edge. */
    fun x(x: Float): Float = ((x * streamWidth - left) / scale).coerceIn(0f, screenWidth - 1f)

    fun y(y: Float): Float = ((y * streamHeight - top) / scale).coerceIn(0f, screenHeight - 1f)
}
