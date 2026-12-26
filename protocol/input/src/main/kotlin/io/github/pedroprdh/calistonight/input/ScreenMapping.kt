// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.input

/** How the screen goes into a picture of another shape. */
enum class PictureMode {
    /** The whole screen, with black bars. */
    FIT,

    /** The whole screen, deformed to fill the picture. */
    STRETCH,

    /** Fills the picture keeping proportions; the edges that do not fit are lost. */
    CROP,

    /** The screen itself takes the shape of the picture while streaming. */
    RESIZE,
}

/** Where a point of the streamed picture falls on the screen. */
class ScreenMapping(
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val screenWidth: Int,
    private val screenHeight: Int,
    mode: PictureMode = PictureMode.FIT,
    /** How far from the middle of the screen the picture is centred, in screen pixels. */
    shiftX: Int = 0,
    shiftY: Int = 0,
) {
    // Picture pixels per screen pixel.
    private val scaleX: Float
    private val scaleY: Float

    init {
        val horizontal = streamWidth.toFloat() / screenWidth
        val vertical = streamHeight.toFloat() / screenHeight
        // A resized screen has the picture's shape; FIT also covers a resize that failed.
        val uniform = when (mode) {
            PictureMode.CROP -> maxOf(horizontal, vertical)
            PictureMode.FIT, PictureMode.RESIZE -> minOf(horizontal, vertical)
            PictureMode.STRETCH -> null
        }
        scaleX = uniform ?: horizontal
        scaleY = uniform ?: vertical
    }

    private val left = (streamWidth - screenWidth * scaleX) / 2 - shiftX * scaleX
    private val top = (streamHeight - screenHeight * scaleY) / 2 - shiftY * scaleY

    /** [x] and [y] go from 0 to 1 across the picture; points on the bars stick to the edge. */
    fun x(x: Float): Float = ((x * streamWidth - left) / scaleX).coerceIn(0f, screenWidth - 1f)

    fun y(y: Float): Float = ((y * streamHeight - top) / scaleY).coerceIn(0f, screenHeight - 1f)
}

/**
 * The screen size that shows a [streamWidth]×[streamHeight] picture without bars: the largest
 * rectangle of that shape in the panel. Both the panel size and the result are in the panel's
 * natural orientation, as `wm size` takes it, so it holds however the tablet is turned: with
 * the long side of the screen along the long side of the picture.
 */
fun shapedScreenSize(panelWidth: Int, panelHeight: Int, streamWidth: Int, streamHeight: Int): Pair<Int, Int> {
    val panelLong = maxOf(panelWidth, panelHeight)
    val panelShort = minOf(panelWidth, panelHeight)
    val streamLong = maxOf(streamWidth, streamHeight).toLong()
    val streamShort = minOf(streamWidth, streamHeight)
    var long = panelLong
    var short = (long * streamShort / streamLong).toInt()
    if (short > panelShort) {
        short = panelShort
        long = (short * streamLong / streamShort).toInt()
    }
    long -= long % 2
    short -= short % 2
    return if (panelWidth >= panelHeight) long to short else short to long
}
