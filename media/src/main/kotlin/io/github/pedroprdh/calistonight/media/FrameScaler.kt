// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.media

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
import android.view.Surface
import io.github.pedroprdh.calistonight.input.PictureMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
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

    /** The screen changed, as when the tablet is turned. */
    fun setSourceSize(width: Int, height: Int) {
        handler.post {
            if (closed) return@post
            sourceWidth = width
            sourceHeight = height
            texture?.setDefaultBufferSize(width, height)
        }
    }

    /** Sends the last frame again. */
    fun redraw() {
        handler.post { draw(newFrame = false) }
    }

    fun close() {
        handler.post {
            closed = true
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
        }
        if (!hasFrame) return

        var width = outputWidth
        var height = outputHeight
        if (mode == PictureMode.CROP) {
            // A viewport larger than the surface: what falls outside is cut off.
            val scale = maxOf(outputWidth.toFloat() / sourceWidth, outputHeight.toFloat() / sourceHeight)
            width = (sourceWidth * scale).roundToInt()
            height = (sourceHeight * scale).roundToInt()
        }
        GLES20.glViewport((outputWidth - width) / 2, (outputHeight - height) / 2, width, height)
        GLES20.glUniformMatrix4fv(transformLocation, 1, false, transform, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, target, if (newFrame) source.timestamp else System.nanoTime())
        EGL14.eglSwapBuffers(display, target)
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
