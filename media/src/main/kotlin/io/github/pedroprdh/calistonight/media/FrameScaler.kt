// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.media

import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import io.github.pedroprdh.calistonight.input.CropCentering
import io.github.pedroprdh.calistonight.input.PictureMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.roundToInt

/**
 * Redraws frames of one size into a surface of another, stretched or cropped: a virtual
 * display on its own only adds black bars. Draw into [input]; results go to [output].
 */
internal class FrameScaler(
    private val output: Surface,
    private val outputWidth: Int,
    private val outputHeight: Int,
    private var sourceWidth: Int,
    private var sourceHeight: Int,
    private val mode: PictureMode,
    /** What the camera cutout takes from each edge of the screen. */
    private var cutout: Rect,
    private val log: (String) -> Unit,
) {
    private val thread = HandlerThread("screen-scaler").apply { start() }
    private val handler = Handler(thread.looper)

    // Everything below belongs to the scaler thread.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var target: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private val transform = FloatArray(16)
    private var transformLocation = 0
    private var hasFrame = false
    private var closed = false

    lateinit var input: Surface
        private set

    /** How far the crop is centred from the middle of the screen, in screen pixels. */
    @Volatile
    var shift = 0 to 0
        private set

    private var proposed: Pair<Int, Int>? = null
    private var sampledAt = 0L
    private var sampleFramebuffer = 0
    private var sampleTexture = 0
    private var sampleHorizontal = true
    private val samples = ByteBuffer.allocateDirect(SAMPLES * LINES * 4).order(ByteOrder.nativeOrder())
    private val sampler = Runnable { findCentre() }

    init {
        val setUp = FutureTask { setUp() }
        handler.post(setUp)
        try {
            setUp.get(3, TimeUnit.SECONDS)
        } catch (e: Exception) {
            close()
            throw IllegalStateException("cannot scale the screen", e)
        }
    }

    /**
     * The screen changed, as when a phone is turned. Returns once [input] has the new size, so
     * that whatever draws on it can be resized next.
     */
    fun setSourceSize(width: Int, height: Int) {
        shift = 0 to 0
        val resize = FutureTask {
            if (closed) return@FutureTask
            sourceWidth = width
            sourceHeight = height
            texture?.setDefaultBufferSize(width, height)
            // The last frame has the old shape and would be cut in the wrong places.
            hasFrame = false
        }
        handler.post(resize)
        try {
            resize.get(1, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            // The scaler is stuck; the stream will report it.
        }
    }

    /** The cutout moved to another edge, as when a phone is turned the other way round. */
    fun setCutout(insets: Rect) {
        handler.post {
            if (closed || insets == cutout) return@post
            cutout = insets
            shift = 0 to 0
            proposed = null
            draw(newFrame = false)
        }
    }

    /** Sends the last frame again. */
    fun redraw() {
        handler.post { draw(newFrame = false) }
    }

    fun close() {
        handler.post {
            closed = true
            handler.removeCallbacks(sampler)
            texture?.release()
            if (::input.isInitialized) input.release()
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (target != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, target)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
                EGL14.eglReleaseThread()
            }
        }
        thread.quitSafely()
        thread.join(1000)
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no EGL" }
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "no EGL configuration"
        }
        context = EGL14.eglCreateContext(
            display,
            configs[0],
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0,
        )
        target = EGL14.eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, target, target, context)) { "cannot draw on the encoder" }

        val program = program()
        GLES20.glUseProgram(program)
        attribute(program, "aPosition", floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        attribute(program, "aTexture", floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        transformLocation = GLES20.glGetUniformLocation(program, "uTransform")

        val names = IntArray(1)
        GLES20.glGenTextures(1, names, 0)
        val kind = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(kind, names[0])
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val created = SurfaceTexture(names[0])
        created.setDefaultBufferSize(sourceWidth, sourceHeight)
        created.setOnFrameAvailableListener({ draw(newFrame = true) }, handler)
        texture = created
        input = Surface(created)
    }

    private fun draw(newFrame: Boolean) {
        val source = texture
        if (closed || source == null) return
        if (newFrame) {
            source.updateTexImage()
            source.getTransformMatrix(transform)
            hasFrame = true
            if (mode == PictureMode.CROP) {
                // Soon, but not for every frame: reading pixels back is not free.
                handler.removeCallbacks(sampler)
                handler.postDelayed(sampler, maxOf(0, sampledAt + SAMPLE_EVERY_MS - SystemClock.uptimeMillis()))
            }
        }
        if (!hasFrame) return

        var width = outputWidth
        var height = outputHeight
        var x = 0
        var y = 0
        if (mode == PictureMode.CROP) {
            // A viewport larger than the surface: what falls outside is cut off.
            val scale = maxOf(outputWidth.toFloat() / sourceWidth, outputHeight.toFloat() / sourceHeight)
            width = (sourceWidth * scale).roundToInt()
            height = (sourceHeight * scale).roundToInt()
            val (right, down) = shift
            // Never so far that the edge of the screen comes into the picture. GL counts upwards.
            x = ((outputWidth - width) / 2 - (right * scale).roundToInt()).coerceIn(minOf(0, outputWidth - width), 0)
            y = ((outputHeight - height) / 2 + (down * scale).roundToInt()).coerceIn(minOf(0, outputHeight - height), 0)
        }
        GLES20.glViewport(x, y, width, height)
        GLES20.glUniformMatrix4fv(transformLocation, 1, false, transform, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, target, if (newFrame) source.timestamp else System.nanoTime())
        EGL14.eglSwapBuffers(display, target)
    }

    /** Looks at what is black in the last frame, and moves the crop if that says so. */
    private fun findCentre() {
        if (closed || !hasFrame) return
        sampledAt = SystemClock.uptimeMillis()
        val horizontal = sourceWidth.toLong() * outputHeight > sourceHeight.toLong() * outputWidth
        val before = if (horizontal) cutout.left else cutout.top
        val after = if (horizontal) cutout.right else cutout.bottom
        if (before == after) return // no cutout on this axis: the middle is the middle

        val length = if (horizontal) sourceWidth else sourceHeight
        val (black, blackAtEnd) = blackEdges(horizontal)
        val found = CropCentering.shift(
            black * length / SAMPLES,
            blackAtEnd * length / SAMPLES,
            before,
            after,
            length,
        )
        val wanted = found?.let { if (horizontal) it to 0 else 0 to it }
        if (wanted == null || wanted == shift) {
            proposed = null
        } else if (wanted != proposed) {
            // Once may be a passing picture; ask again.
            proposed = wanted
            handler.postDelayed(sampler, SAMPLE_EVERY_MS)
        } else {
            proposed = null
            shift = wanted
            log("crop centred ${found} pixels from the middle of the screen")
            draw(newFrame = false)
        }
    }

    /** @return how many of [SAMPLES] lines across the cut axis are black at its start and at its end. */
    private fun blackEdges(horizontal: Boolean): Pair<Int, Int> {
        val width = if (horizontal) SAMPLES else LINES
        val height = if (horizontal) LINES else SAMPLES
        if (sampleFramebuffer == 0 || sampleHorizontal != horizontal) createSampleBuffer(width, height)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sampleFramebuffer)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUniformMatrix4fv(transformLocation, 1, false, transform, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        samples.position(0)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, samples)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

        fun black(line: Int): Boolean = (0 until LINES).all { other ->
            val at = 4 * if (horizontal) other * width + line else line * width + other
            (0 until 3).all { (samples.get(at + it).toInt() and 0xFF) < BLACK }
        }
        var low = 0
        while (low < SAMPLES && black(low)) low++
        var high = 0
        while (high < SAMPLES && black(SAMPLES - 1 - high)) high++
        // Rows come bottom first, so the top of the screen is at the high end.
        return if (horizontal) low to high else high to low
    }

    private fun createSampleBuffer(width: Int, height: Int) {
        val names = IntArray(1)
        if (sampleFramebuffer == 0) {
            GLES20.glGenFramebuffers(1, names, 0)
            sampleFramebuffer = names[0]
            GLES20.glGenTextures(1, names, 0)
            sampleTexture = names[0]
        }
        sampleHorizontal = width > height
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sampleTexture)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sampleFramebuffer)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, sampleTexture, 0,
        )
    }

    private fun program(): Int {
        val program = GLES20.glCreateProgram()
        for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(program, shader)
        }
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] != 0) { "shader: ${GLES20.glGetProgramInfoLog(program)}" }
        return program
    }

    private fun attribute(program: Int, name: String, values: FloatArray) {
        val buffer = ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(values).position(0)
        val location = GLES20.glGetAttribLocation(program, name)
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(location, 2, GLES20.GL_FLOAT, false, 0, buffer)
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
        const val SAMPLES = 480
        const val LINES = 24
        const val SAMPLE_EVERY_MS = 300L
        const val BLACK = 16

        const val VERTEX = """
            attribute vec4 aPosition;
            attribute vec4 aTexture;
            uniform mat4 uTransform;
            varying vec2 vTexture;
            void main() {
                gl_Position = aPosition;
                vTexture = (uTransform * aTexture).xy;
            }
        """
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            varying vec2 vTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexture);
            }
        """
    }
}
