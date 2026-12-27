// SPDX-License-Identifier: GPL-3.0-only
// Encoder settings adapted from StreamDisplay.java of moonlight-host-android (c) Rasul
// Nurmamedow, GPL-3.0.
package io.github.pedroprdh.calistonight.media

import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import io.github.pedroprdh.calistonight.input.PictureMode
import io.github.pedroprdh.calistonight.stream.EncodedFrame
import io.github.pedroprdh.calistonight.stream.FrameSink
import io.github.pedroprdh.calistonight.stream.VideoCodec
import io.github.pedroprdh.calistonight.stream.VideoColor
import io.github.pedroprdh.calistonight.stream.VideoConfig
import io.github.pedroprdh.calistonight.stream.VideoSource
import io.github.pedroprdh.calistonight.stream.declaredProfile
import io.github.pedroprdh.calistonight.stream.h264Level
import io.github.pedroprdh.calistonight.stream.hevcLevel
import io.github.pedroprdh.calistonight.stream.nalTypes
import kotlin.concurrent.thread

/** Ceilings on what a client may ask for. Zero means no ceiling. */
data class VideoLimits(
    val maxHeight: Int = 0,
    val maxFps: Int = 0,
    val maxBitrateKbps: Int = 0,
    val picture: PictureMode = PictureMode.FIT,
    val allowHevc: Boolean = false,
    /** Lower the bitrate while the network is losing video. */
    val adaptiveBitrate: Boolean = true,
    /** Of the bitrate that would otherwise be used; below 100 while the device is hot. */
    val bitratePercent: Int = 100,
    /** For watching films and videos: fewer frames with more bits in each. */
    val media: Boolean = false,
)

/** Changes the shape of the screen for [PictureMode.RESIZE]. */
interface ScreenResizer {
    /** Gives the screen the shape of a [width]×[height] picture. False if it cannot. */
    fun match(width: Int, height: Int): Boolean

    fun restore()
}

/**
 * The screen as H.264: a [MediaProjection] mirrored into the input surface of a hardware
 * encoder. The projection outlives streams; each stream gets its own encoder.
 */
class ScreenVideoSource(
    context: Context,
    /** Moonlight shows this when a stream is launched without screen capture. */
    private val unavailableMessage: String,
    private val limits: () -> VideoLimits,
    private val resizer: ScreenResizer,
    /** The encoder died during a stream. Called on the encoder thread. */
    private val onFailure: () -> Unit,
    private val log: (String) -> Unit,
) : VideoSource {
    private class Encoder(
        val codec: MediaCodec,
        val surface: Surface,
        val width: Int,
        val height: Int,
        /** The most it is to use, before the network and the temperature have their say. */
        val bitsPerSecond: Int,
        val fps: Int,
        val videoCodec: VideoCodec,
        val media: Boolean,
    ) {
        @Volatile var active = true
        var thread: Thread? = null

        /** Stretches or crops between the screen and [surface]. */
        var scaler: FrameScaler? = null

        /** What the virtual display draws on. */
        val displayTarget: Surface get() = scaler?.input ?: surface

        fun release() {
            scaler?.close()
            try {
                codec.stop()
            } catch (e: IllegalStateException) {
                // Already failed; releasing is all that is left.
            }
            codec.release()
            surface.release()
        }
    }

    private val dpi = context.resources.displayMetrics.densityDpi
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var projection: MediaProjection? = null // guarded by lock

    // Android 14+ allows one virtual display per projection, so streams share it.
    private var display: VirtualDisplay? = null // guarded by lock
    private var encoder: Encoder? = null // guarded by lock

    @Volatile private var keyFrameWanted = false

    private var resized = false // only touched by start and stop
    private var streaming: Pair<VideoConfig, FrameSink>? = null // likewise
    private var networkPercent = 100 // guarded by lock
    private var heatPercent = 100 // guarded by lock
    private var screenSize = Point() // guarded by lock

    // A scaled picture follows the screen when the tablet is turned.
    private val rotationListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            synchronized(lock) {
                val scaler = encoder?.scaler ?: return
                val size = currentScreenSize()
                val cutout = currentCutout()
                if (size == screenSize) {
                    // Turned end over end: the same shape, with the cutout on the other side.
                    scaler.setCutout(cutout)
                    return
                }
                screenSize = size
                // Buffers of the new size first, and the surface attached again so that the
                // system sizes what it draws to them.
                display?.surface = null
                scaler.setSourceSize(size.x, size.y)
                scaler.setCutout(cutout)
                display?.resize(size.x, size.y, dpi)
                display?.surface = scaler.input
                log("screen turned: ${size.x}x${size.y}")
            }
        }
    }

    private fun currentScreenSize() = Point().also {
        @Suppress("DEPRECATION")
        displays.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it)
    }

    private fun currentCutout(): Rect = displays.getDisplay(Display.DEFAULT_DISPLAY).cutout
        ?.let { Rect(it.safeInsetLeft, it.safeInsetTop, it.safeInsetRight, it.safeInsetBottom) }
        ?: Rect()

    /** How far from the middle of the screen the picture is being cropped, in screen pixels. */
    fun cropShift(): Pair<Int, Int> = synchronized(lock) { encoder?.scaler?.shift ?: (0 to 0) }

    /** Takes ownership of [granted]. [onLost] runs on the main thread if the system ends it. */
    fun attach(granted: MediaProjection, onLost: () -> Unit) {
        release()
        synchronized(lock) { projection = granted }
        // Android 14+ requires the callback before the virtual display exists.
        granted.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    synchronized(lock) {
                        if (projection !== granted) return
                        forgetProjection()
                    }
                    onLost()
                }
            },
            mainHandler,
        )
    }

    /** Null while the screen capture is not allowed. */
    fun currentProjection(): MediaProjection? = synchronized(lock) { projection }

    /** Gives the screen capture back to the system. */
    fun release() {
        val old = synchronized(lock) { projection.also { forgetProjection() } }
        old?.stop()
    }

    /** Must hold [lock]. */
    private fun forgetProjection() {
        display?.release()
        display = null
        projection = null
    }

    override fun unavailableReason(): String? =
        if (synchronized(lock) { projection } == null) unavailableMessage else null

    override fun offersHevc(): Boolean = limits().allowHevc && hasHevcEncoder

    override fun favorsQuality(): Boolean = limits().media

    override fun start(config: VideoConfig, sink: FrameSink) {
        stop()
        val settings = limits()
        if (settings.picture == PictureMode.RESIZE) {
            resized = resizer.match(config.width, config.height)
            if (!resized) log("cannot resize the screen; streaming it with bars")
        }
        val created = try {
            createEncoder(config, settings)
        } catch (e: Exception) {
            restoreScreen()
            throw e
        }
        synchronized(lock) {
            networkPercent = 100
            heatPercent = settings.bitratePercent
        }
        try {
            attach(created, settings.picture, sink)
        } catch (e: RuntimeException) {
            restoreScreen()
            throw e
        }
        streaming = config to sink
        displays.registerDisplayListener(rotationListener, mainHandler)
    }

    /** Points the screen at [created] and starts taking its frames. Releases it on failure. */
    private fun attach(created: Encoder, picture: PictureMode, sink: FrameSink) {
        try {
            synchronized(lock) {
                val granted = checkNotNull(projection) { "screen capture is not allowed" }
                var width = created.width
                var height = created.height
                if (picture == PictureMode.STRETCH || picture == PictureMode.CROP) {
                    // The display takes the screen's shape, so nothing adds bars before scaling.
                    screenSize = currentScreenSize()
                    created.scaler = FrameScaler(
                        created.surface, width, height, screenSize.x, screenSize.y, picture, currentCutout(), log,
                    )
                    width = screenSize.x
                    height = screenSize.y
                }
                val current = display
                if (current == null) {
                    display = granted.createVirtualDisplay(
                        "Calistonight",
                        width,
                        height,
                        dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        created.displayTarget,
                        null,
                        null,
                    )
                } else {
                    current.resize(width, height, dpi)
                    current.surface = created.displayTarget
                }
                encoder = created
                applyBitrate(created)
            }
        } catch (e: RuntimeException) {
            created.release()
            throw e
        }
        keyFrameWanted = true
        created.thread = thread(name = "screen-encoder") { drain(created, sink) }
    }

    /**
     * A new bitrate is taken by the running encoder; a new frame rate needs another encoder,
     * whose first frame is a key frame with the same size, so the client carries on.
     */
    override fun applyLimits() {
        val (config, sink) = streaming ?: return
        val settings = limits()
        val current = synchronized(lock) {
            heatPercent = settings.bitratePercent
            encoder?.also(::applyBitrate)
        } ?: return
        if (frameRate(config, settings) == current.fps && settings.media == current.media) return
        val created = try {
            createEncoder(config, settings)
        } catch (e: Exception) {
            log("keeping the frame rate, cannot start another encoder: $e")
            return
        }
        detach()
        try {
            attach(created, settings.picture, sink)
        } catch (e: RuntimeException) {
            log("cannot change the frame rate: $e")
            onFailure()
        }
    }

    /** Takes the screen away from the running encoder and releases it. */
    private fun detach() {
        val old = synchronized(lock) {
            val current = encoder ?: return
            encoder = null
            display?.surface = null
            current
        }
        old.active = false
        old.thread?.join(1000)
        old.release()
    }

    private fun restoreScreen() {
        if (!resized) return
        resized = false
        resizer.restore()
    }

    override fun requestKeyFrame() {
        keyFrameWanted = true
        synchronized(lock) {
            try {
                encoder?.codec?.setParameters(
                    Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) },
                )
            } catch (e: IllegalStateException) {
                log("cannot request a key frame: $e")
            }
        }
    }

    override fun adaptsBitrate(): Boolean = limits().adaptiveBitrate

    override fun setBitratePercent(percent: Int) {
        synchronized(lock) {
            networkPercent = percent
            encoder?.let(::applyBitrate)
        }
    }

    /** Must hold [lock]. */
    private fun applyBitrate(target: Encoder) {
        val bits = (target.bitsPerSecond.toLong() * networkPercent * heatPercent / 10_000).toInt()
        try {
            target.codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bits) })
        } catch (e: IllegalStateException) {
            log("cannot change the bitrate: $e")
        }
    }

    override fun stop() {
        if (streaming == null) return
        streaming = null
        displays.unregisterDisplayListener(rotationListener)
        detach()
        restoreScreen()
    }

    private fun frameRate(config: VideoConfig, limits: VideoLimits): Int {
        // Films have 24 or 30 frames a second; the bitrate is shared among fewer of them.
        val wanted = if (limits.media) minOf(config.fps, MEDIA_FPS) else config.fps
        return if (limits.maxFps > 0) minOf(wanted, limits.maxFps) else wanted
    }

    private fun createEncoder(config: VideoConfig, limits: VideoLimits): Encoder {
        val fps = frameRate(config, limits)
        // Half as much again as the client asks for when quality matters most.
        val wanted = if (limits.media) minOf(config.bitrateKbps * 3 / 2, MAX_MEDIA_KBPS) else config.bitrateKbps
        val bitrate = if (limits.maxBitrateKbps > 0) minOf(wanted, limits.maxBitrateKbps) else wanted
        val mime = when (config.codec) {
            VideoCodec.H264 -> MediaFormat.MIMETYPE_VIDEO_AVC
            VideoCodec.HEVC -> MediaFormat.MIMETYPE_VIDEO_HEVC
        }
        // Some encoders reject optional keys: first drop profile and colour, then the rest.
        var attempt = 0
        while (true) {
            val codec = MediaCodec.createEncoderByType(mime)
            try {
                val (width, height) = supportedSize(codec, mime, config.width, config.height, limits.maxHeight)
                val format = format(mime, width, height, fps, bitrate * 1000, lowLatency = attempt < 2)
                if (attempt == 0) {
                    setProfile(format, codec, config.codec, width, height, fps, bitrate)
                    config.color?.let { setColor(format, it) }
                }
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surface = codec.createInputSurface()
                codec.start()
                val mode = if (limits.media) ", media mode" else ""
                log("encoder ${codec.name}: ${width}x$height, $fps fps, $bitrate kbit/s, colours ${config.color}$mode")
                return Encoder(codec, surface, width, height, bitrate * 1000, fps, config.codec, limits.media)
            } catch (e: RuntimeException) {
                codec.release()
                if (attempt == 2) throw e
                log("encoder rejected the ${if (attempt == 0) "profile and colour" else "low-latency"} settings: $e")
                attempt++
            }
        }
    }

    /**
     * H.264 High profile looks better than Baseline at the same bitrate, and the lowest level
     * that fits keeps receivers from refusing the stream or holding frames back.
     */
    private fun setProfile(
        format: MediaFormat,
        codec: MediaCodec,
        videoCodec: VideoCodec,
        width: Int,
        height: Int,
        fps: Int,
        kbps: Int,
    ) {
        val (profile, level) = when (videoCodec) {
            VideoCodec.H264 -> CodecProfileLevel.AVCProfileHigh to
                AVC_LEVELS.getValue(h264Level(width, height, fps, kbps))
            VideoCodec.HEVC -> CodecProfileLevel.HEVCProfileMain to
                HEVC_LEVELS.getValue(hevcLevel(width, height, fps, kbps))
        }
        val mime = format.getString(MediaFormat.KEY_MIME)
        val offered = codec.codecInfo.getCapabilitiesForType(mime).profileLevels
        if (offered.none { it.profile == profile }) return
        format.setInteger(MediaFormat.KEY_PROFILE, profile)
        format.setInteger(MediaFormat.KEY_LEVEL, level)
    }

    /** Converts the screen's RGB the way the receiver will convert it back. */
    private fun setColor(format: MediaFormat, color: VideoColor) {
        format.setInteger(
            MediaFormat.KEY_COLOR_STANDARD,
            if (color.bt709) MediaFormat.COLOR_STANDARD_BT709 else MediaFormat.COLOR_STANDARD_BT601_NTSC,
        )
        format.setInteger(
            MediaFormat.KEY_COLOR_RANGE,
            if (color.fullRange) MediaFormat.COLOR_RANGE_FULL else MediaFormat.COLOR_RANGE_LIMITED,
        )
        format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    }

    /** The requested size, scaled down with the same shape until the encoder takes it. */
    private fun supportedSize(
        codec: MediaCodec,
        mime: String,
        width: Int,
        height: Int,
        maxHeight: Int,
    ): Pair<Int, Int> {
        val video = checkNotNull(codec.codecInfo.getCapabilitiesForType(mime).videoCapabilities)
        var target = if (maxHeight in 1 until height) maxHeight else height
        while (target >= 240) {
            val w = align((width.toLong() * target / height).toInt(), video.widthAlignment)
            val h = align(target, video.heightAlignment)
            if (video.isSizeSupported(w, h)) return w to h
            target = target * 3 / 4
        }
        throw IllegalStateException("the encoder cannot do ${width}x$height")
    }

    private fun align(value: Int, alignment: Int): Int {
        val step = maxOf(2, alignment)
        return value / step * step
    }

    private fun format(mime: String, width: Int, height: Int, fps: Int, bitsPerSecond: Int, lowLatency: Boolean) =
        MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitsPerSecond)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            // The mirrored screen refreshes at the panel rate, often 120 Hz or more.
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())
            // No periodic key frames (bursts on Wi-Fi): the client asks when it needs one.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 3600)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            if (lowLatency) {
                setInteger(MediaFormat.KEY_PRIORITY, 0) // real time
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
        }

    private fun drain(source: Encoder, sink: FrameSink) {
        val info = MediaCodec.BufferInfo()
        var data = ByteArray(256 * 1024)
        var codecConfig: ByteArray? = null
        var lastOutput = System.nanoTime()
        var described = false
        try {
            while (source.active) {
                val index = source.codec.dequeueOutputBuffer(info, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // Some encoders may give the parameter sets only here, not in a buffer of their own.
                    parameterSets(source.codec.outputFormat)?.let { codecConfig = it }
                    continue
                }
                if (index < 0) {
                    // A still screen gives the encoder nothing to make a key frame from.
                    val now = System.nanoTime()
                    if (keyFrameWanted && now - lastOutput > REDRAW_AFTER_NANOS) {
                        lastOutput = now
                        redraw(source)
                    }
                    continue
                }
                val size = info.size
                if (data.size < size) data = ByteArray(size + size / 2)
                source.codec.getOutputBuffer(index)?.apply {
                    position(info.offset)
                    get(data, 0, size)
                }
                source.codec.releaseOutputBuffer(index, false)
                if (size == 0) continue
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    codecConfig = data.copyOf(size)
                    continue
                }
                lastOutput = System.nanoTime()
                val keyFrame = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                if (keyFrame) keyFrameWanted = false
                if (keyFrame && !described) {
                    // For the diagnostic report: what a receiver that shows nothing was sent.
                    described = true
                    log(
                        "first key frame (${source.videoCodec}): parameter sets " +
                            "${codecConfig?.let { nalTypes(source.videoCodec, it) }}, frame " +
                            "${nalTypes(source.videoCodec, data, size)}",
                    )
                    // The bytes say which profile, level and buffering the decoder is asked for.
                    codecConfig?.let { bytes ->
                        declaredProfile(source.videoCodec, bytes)?.let { log("the video declares $it") }
                        log("parameter set bytes: " + bytes.joinToString("") { "%02x".format(it) })
                    }
                }
                sink.onFrame(EncodedFrame(data, size, info.presentationTimeUs, keyFrame, codecConfig))
            }
        } catch (e: RuntimeException) {
            if (source.active) {
                log("video encoder failed: $e")
                onFailure()
            }
        }
    }

    /** SPS and PPS (and VPS) as the output format lists them, in Annex B form. */
    private fun parameterSets(format: MediaFormat): ByteArray? {
        var all = ByteArray(0)
        for (key in listOf("csd-0", "csd-1", "csd-2")) {
            val buffer = format.getByteBuffer(key)?.duplicate() ?: continue
            all += ByteArray(buffer.remaining()).also { buffer.get(it) }
        }
        return all.takeIf { it.isNotEmpty() }
    }

    /** Reattaching the surface makes the system compose the screen again. */
    private fun redraw(source: Encoder) {
        synchronized(lock) {
            if (encoder !== source) return
            display?.surface = null
            display?.surface = source.displayTarget
            source.scaler?.redraw()
        }
    }

    private companion object {
        // A software HEVC encoder could not keep up with a screen.
        val hasHevcEncoder by lazy {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.isHardwareAccelerated &&
                    info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }
            }
        }
        const val REDRAW_AFTER_NANOS = 250_000_000L
        const val MEDIA_FPS = 30
        const val MAX_MEDIA_KBPS = 100_000

        // Keyed by level times ten, as h264Level and hevcLevel give it.
        val AVC_LEVELS = mapOf(
            31 to CodecProfileLevel.AVCLevel31,
            32 to CodecProfileLevel.AVCLevel32,
            40 to CodecProfileLevel.AVCLevel4,
            41 to CodecProfileLevel.AVCLevel41,
            42 to CodecProfileLevel.AVCLevel42,
            50 to CodecProfileLevel.AVCLevel5,
            51 to CodecProfileLevel.AVCLevel51,
            52 to CodecProfileLevel.AVCLevel52,
        )
        val HEVC_LEVELS = mapOf(
            31 to CodecProfileLevel.HEVCMainTierLevel31,
            40 to CodecProfileLevel.HEVCMainTierLevel4,
            41 to CodecProfileLevel.HEVCMainTierLevel41,
            50 to CodecProfileLevel.HEVCMainTierLevel5,
            51 to CodecProfileLevel.HEVCMainTierLevel51,
            52 to CodecProfileLevel.HEVCMainTierLevel52,
            60 to CodecProfileLevel.HEVCMainTierLevel6,
        )
    }
}
