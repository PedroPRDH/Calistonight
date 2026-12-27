// SPDX-License-Identifier: GPL-3.0-only
// Session flow adapted from MoonlightSession.java of moonlight-host-android (c) Rasul
// Nurmamedow, GPL-3.0.
package io.github.pedroprdh.calistonight.stream

import io.github.pedroprdh.calistonight.input.InputParser
import io.github.pedroprdh.calistonight.input.InputSink
import io.github.pedroprdh.calistonight.nvhttp.LaunchException
import io.github.pedroprdh.calistonight.nvhttp.LaunchHandler
import io.github.pedroprdh.calistonight.nvhttp.LaunchRequest
import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** The host ports of a stream; the client learns them from /launch and RTSP. */
data class StreamPorts(
    val rtsp: Int = 48010,
    val video: Int = 47998,
    val control: Int = 47999,
    val audio: Int = 48000,
)

/** How a stream is going, over the last second. */
data class StreamStats(
    val width: Int,
    val height: Int,
    val codec: VideoCodec,
    val fps: Int,
    val kbps: Int,
    val encrypted: Boolean,
    /** Of the requested bitrate; below 100 while the network is losing video. */
    val bitratePercent: Int,
    /** Frames since the stream started that arrived damaged: repaired or not. */
    val repairedFrames: Int,
    val lostFrames: Int,
)

/**
 * The streaming side of the host: RTSP handshake, encrypted control channel and video packets,
 * for one client at a time. Sockets stay open from [start] to [close]; a session exists from
 * /launch until the client leaves.
 *
 * Only the address that launched can talk to the session.
 */
class StreamServer(
    private val video: VideoSource,
    private val audio: AudioSource = AudioSource.None,
    /** Called on the control thread. */
    private val input: InputSink = InputSink.None,
    private val ports: StreamPorts = StreamPorts(),
    private val log: (String) -> Unit = {},
    /** Gets the client while a session exists, null afterwards. Any thread. */
    private val onSessionChanged: (client: InetAddress?) -> Unit = {},
    /** Lets tests lose packets. */
    private val datagramFilter: () -> Boolean = { true },
    /** Lets tests use sockets that lock as Android's do. */
    private val newDatagramSocket: (port: Int) -> DatagramSocket = ::DatagramSocket,
    /** Whether to ask clients to take the video encrypted. Read at each new stream. */
    private val encryptVideo: () -> Boolean = { true },
    /** Once a second while video is being sent. Called on the control thread. */
    private val onStats: (StreamStats) -> Unit = {},
) : LaunchHandler, Closeable {
    private class Session(val client: InetAddress, key: ByteArray, val keyId: Int) {
        val key = SecretKeySpec(key, "AES")
        val crypto = ControlCrypto(this.key)
        val connectData = random.nextInt()
        val pingPayload = String(CharArray(16) { ALPHABET[random.nextInt(ALPHABET.length)] })
        val createdAt = System.nanoTime()

        @Volatile var announcement: Announcement? = null
        @Volatile var videoPeer: InetSocketAddress? = null
        var playing = false // guarded by lock
        var videoStarted = false // guarded by lock
        @Volatile var audioPeer: InetSocketAddress? = null
        var audioStarted = false // guarded by lock
        var encoder: OpusEncoder? = null // media thread only
        @Volatile var offersVideoEncryption = false
        @Volatile var videoEncryption: VideoEncryption? = null
        var bitrate: BitrateController? = null // control thread only, like the three below
        var repairedFrames = 0
        var lostFrames = 0
        var lastRepaired = -1
        var controlPeer = 0L // control thread only
        var inputStarted = false // control thread only

        // Totals for the log; the first two are written by the encoder thread.
        @Volatile var framesSent = 0
        @Volatile var bytesSent = 0L
        @Volatile var framesUnsent = 0 // also written by the encoder thread
        @Volatile var latencyTotal = 0L // tenths of a millisecond, written by the encoder thread
        @Volatile var latencyFrames = 0 // likewise
        var keyFramesAsked = 0 // control thread only
        var reportedAt = 0L // control thread only, like the three below
        var reportedFrames = 0
        var reportedBytes = 0L
        var reportedKeyFrames = 0
        var reportedLatencyTotal = 0L // control thread only
        var reportedLatencyFrames = 0 // likewise
        var statsAt = 0L
        var statsFrames = 0
        var statsBytes = 0L
    }

    private val lock = Any()
    @Volatile private var session: Session? = null
    @Volatile private var running = false

    private var rtsp: ServerSocket? = null
    private var videoSocket: DatagramSocket? = null
    private var audioSocket: DatagramSocket? = null
    private var controlThread: Thread? = null
    private val controlTasks = ConcurrentLinkedQueue<(EnetHost) -> Unit>()

    // Starting and stopping the encoders happens here, in order.
    private val mediaExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { Thread(it, "stream-media") }

    val rtspPort: Int get() = rtsp?.localPort ?: 0

    /**
     * Opens the ports.
     * @throws IOException or IllegalStateException if one is taken.
     * @throws UnsatisfiedLinkError without the native library.
     */
    fun start() {
        try {
            rtsp = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(ports.rtsp))
            }
            videoSocket = newDatagramSocket(ports.video).apply { sendBufferSize = 4 shl 20 }
            audioSocket = newDatagramSocket(ports.audio)
            running = true
            startControlThread()
        } catch (e: Throwable) {
            close()
            throw e
        }
        thread(name = "stream-rtsp") { acceptRtsp() }
        thread(name = "stream-video-ping") { receiveVideoPings() }
        thread(name = "stream-audio-ping") { receiveAudioPings() }
    }

    override val isStreaming: Boolean get() = session != null

    override val offersHevc: Boolean get() = video.offersHevc()

    /** Has the video source take up limits that changed during a stream. Any thread. */
    fun refreshVideoLimits() = runOnMediaThread { video.applyLimits() }

    override fun launch(request: LaunchRequest): Int {
        if (!running) throw LaunchException("The host is stopping")
        video.unavailableReason()?.let { throw LaunchException(it) }
        session?.let { end(it, "replaced by a new launch", notifyClient = true) }
        synchronized(lock) { session = Session(request.clientAddress, request.key, request.keyId) }
        log("session launched by ${request.clientAddress.hostAddress}")
        onSessionChanged(request.clientAddress)
        return rtspPort
    }

    override fun cancel() {
        session?.let { end(it, "cancelled", notifyClient = true) }
    }

    override fun close() {
        cancel()
        running = false
        rtsp?.close()
        videoSocket?.close()
        audioSocket?.close()
        controlThread?.join(1000)
        mediaExecutor.shutdown()
        mediaExecutor.awaitTermination(2, TimeUnit.SECONDS)
    }

    private fun end(ending: Session, reason: String, notifyClient: Boolean) {
        synchronized(lock) {
            if (session !== ending) return
            session = null
        }
        log("session ended: $reason")
        runOnMediaThread {
            video.stop()
            audio.stop()
            ending.encoder?.close()
            ending.encoder = null
        }
        controlTasks.add { enet ->
            if (ending.inputStarted) deliverInput { input.endSession() }
            ending.inputStarted = false
            val peer = ending.controlPeer
            if (peer != 0L) {
                if (notifyClient) enet.send(peer, ending.crypto.encrypt(terminationMessage()))
                enet.disconnect(peer)
                ending.controlPeer = 0
            }
        }
        onSessionChanged(null)
    }

    private fun runOnMediaThread(task: () -> Unit) {
        if (!mediaExecutor.isShutdown) {
            mediaExecutor.execute {
                try {
                    task()
                } catch (e: Exception) {
                    log("media source failed: $e")
                } catch (e: UnsatisfiedLinkError) {
                    log("media source failed: $e")
                }
            }
        }
    }

    // ---- RTSP ----

    private fun acceptRtsp() {
        val server = rtsp ?: return
        while (running) {
            try {
                server.accept().use { handleRtsp(it) }
            } catch (e: IOException) {
                if (running) log("RTSP: $e")
            } catch (e: RuntimeException) {
                // A request we cannot digest must not take the host down.
                log("RTSP request failed: $e")
            }
        }
    }

    private fun handleRtsp(socket: Socket) {
        val current = session
        if (current == null || socket.inetAddress != current.client) return
        socket.soTimeout = 10_000
        socket.tcpNoDelay = true
        val request = RtspRequest.read(socket.getInputStream().buffered()) ?: return

        var status = "200 OK"
        val headers = StringBuilder()
        var body = ""
        when (request.method) {
            "OPTIONS" -> Unit
            "DESCRIBE" -> body = describe(current)
            "SETUP" -> {
                // e.g. streamid=control/13/0
                val type = request.target.substringAfter('=', "").substringBefore('/')
                val port = when (type) {
                    "audio" -> ports.audio
                    "video" -> videoSocket?.localPort
                    "control" -> ports.control
                    else -> null
                }
                if (port == null) {
                    status = "404 NOT FOUND"
                } else {
                    headers.append("Session: DEADBEEFCAFE;timeout = 90\r\n")
                    headers.append("Transport: server_port=$port\r\n")
                    if (type == "control") {
                        headers.append("X-SS-Connect-Data: ${current.connectData.toUInt()}\r\n")
                    } else {
                        headers.append("X-SS-Ping-Payload: ${current.pingPayload}\r\n")
                    }
                }
            }
            "ANNOUNCE" -> {
                val announcement = Announcement.parse(request.body)
                if (announcement == null) {
                    status = "400 BAD REQUEST"
                } else {
                    current.announcement = announcement
                    current.crypto.version2 = announcement.encryptionFlags and ENCRYPT_CONTROL != 0
                    if (current.offersVideoEncryption && announcement.encryptionFlags and ENCRYPT_VIDEO != 0) {
                        current.videoEncryption = VideoEncryption(current.key)
                    }
                    log(
                        "client asks for ${announcement.video}, packet size ${announcement.packetSize}, " +
                            "reference frames ${announcement.referenceFrames}, " +
                            "priority ${announcement.videoQos}/${announcement.audioQos}",
                    )
                }
            }
            "PLAY" -> synchronized(lock) {
                current.playing = true
                startVideoIfReady(current)
                startAudioIfReady(current)
            }
            else -> status = "404 NOT FOUND"
        }

        val payload = body.toByteArray()
        val head = "RTSP/1.0 $status\r\nCSeq: ${request.sequence}\r\n$headers" +
            (if (payload.isNotEmpty()) "Content-length: ${payload.size}\r\n" else "") + "\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.US_ASCII) + payload)
            flush()
        }
        // The client reads until the connection closes.
    }

    /**
     * DSCP marking, which Wi-Fi turns into its video and voice queues. Only from the thread that
     * receives on [socket]: Android locks a datagram socket while it receives, so another thread
     * would wait here until the next packet, which the client sends only after the handshake.
     * @param wanted non-zero if the client asks for marking, null before it has said.
     * @return the traffic class [socket] has now.
     */
    private fun mark(socket: DatagramSocket, marked: Int, wanted: Int?, trafficClass: Int): Int {
        // Cleared too: the last client may have asked for it.
        val next = if (wanted == null) marked else if (wanted != 0) trafficClass else 0
        if (next != marked) {
            try {
                socket.trafficClass = next
            } catch (e: SocketException) {
                log("cannot mark the packets for priority: $e")
            }
        }
        return next
    }

    private fun describe(current: Session): String {
        // Requested, not just supported: clients that can decrypt then do it without being told to.
        current.offersVideoEncryption = encryptVideo()
        val videoFlag = if (current.offersVideoEncryption) ENCRYPT_VIDEO else 0
        return "a=x-ss-general.featureFlags:$PEN_TOUCH_EVENTS\r\n" +
            "a=x-ss-general.encryptionSupported:${ENCRYPT_CONTROL or ENCRYPT_AUDIO or videoFlag}\r\n" +
            "a=x-ss-general.encryptionRequested:${ENCRYPT_CONTROL or videoFlag}\r\n" +
            AudioLayout.ALL.joinToString("") { "a=fmtp:97 surround-params=${it.surroundParams}\r\n" } +
            // How GameStream says HEVC is on offer: the start of a VPS.
            (if (video.offersHevc()) "sprop-parameter-sets=AAAAAU\r\n" else "")
    }

    // ---- Video ----

    private fun receiveVideoPings() {
        val socket = videoSocket ?: return
        val packet = DatagramPacket(ByteArray(256), 256)
        var marked = 0
        while (running) {
            try {
                packet.length = packet.data.size
                socket.receive(packet)
            } catch (e: IOException) {
                if (running) log("video socket: $e")
                continue
            }
            val current = session ?: continue
            if (packet.address != current.client || !isPing(packet, current)) continue
            marked = mark(socket, marked, current.announcement?.videoQos, VIDEO_TRAFFIC_CLASS)
            val peer = packet.socketAddress as InetSocketAddress
            if (peer == current.videoPeer) continue
            synchronized(lock) {
                current.videoPeer = peer
                startVideoIfReady(current)
            }
            video.requestKeyFrame()
        }
    }

    private fun isPing(packet: DatagramPacket, current: Session): Boolean {
        val text = String(packet.data, 0, minOf(packet.length, 16), Charsets.US_ASCII)
        return text == current.pingPayload || text == "PING"
    }

    /** Must hold [lock]. */
    private fun startVideoIfReady(current: Session) {
        val announcement = current.announcement ?: return
        if (current !== session || current.videoStarted || !current.playing || current.videoPeer == null) return
        current.videoStarted = true
        val packetizer = VideoPacketizer(announcement.packetSize, announcement.minParity)
        val sink = FrameSink { frame -> sendFrame(current, packetizer, frame) }
        runOnMediaThread {
            if (session !== current) return@runOnMediaThread
            try {
                video.start(announcement.video, sink)
                log(if (current.videoEncryption != null) "video started, encrypted" else "video started")
            } catch (e: Exception) {
                log("cannot start the video: $e")
                end(current, "video failed", notifyClient = true)
            }
        }
    }

    private fun sendFrame(current: Session, packetizer: VideoPacketizer, frame: EncodedFrame) {
        val socket = videoSocket ?: return
        val peer = current.videoPeer ?: return
        if (session !== current) return
        var burst = 0
        var failed = false
        val latency = hostLatency(System.nanoTime() / 1000, frame.presentationTimeUs)
        val sent = synchronized(packetizer) {
            packetizer.packetize(frame, latency) { buffer, offset, length ->
                if (!datagramFilter()) return@packetize
                val encryption = current.videoEncryption
                val datagram = if (encryption == null) {
                    DatagramPacket(buffer, offset, length, peer)
                } else {
                    val sealed = encryption.seal(buffer, offset, length)
                    DatagramPacket(sealed, length + VideoEncryption.OVERHEAD, peer)
                }
                try {
                    socket.send(datagram)
                } catch (e: IOException) {
                    failed = true
                }
                // Spread large frames a little: Wi-Fi drops long bursts.
                if (++burst == PACKETS_PER_BURST) {
                    burst = 0
                    LockSupport.parkNanos(BURST_PAUSE_NANOS)
                }
            }
        }
        if (latency > 0) {
            current.latencyTotal += latency
            current.latencyFrames++
        }
        current.framesSent++
        current.bytesSent += frame.length
        // Said once; the periodic report counts them. A line per frame would push everything else
        // out of the diagnostic report while the network is down.
        if (failed && running && current.framesUnsent++ == 0) log("some video packets could not be sent")
        if (!sent) video.requestKeyFrame()
    }

    // ---- Audio ----

    private fun receiveAudioPings() {
        val socket = audioSocket ?: return
        val packet = DatagramPacket(ByteArray(256), 256)
        var marked = 0
        while (running) {
            try {
                packet.length = packet.data.size
                socket.receive(packet)
            } catch (e: IOException) {
                if (running) log("audio socket: $e")
                continue
            }
            val current = session ?: continue
            if (packet.address != current.client || !isPing(packet, current)) continue
            marked = mark(socket, marked, current.announcement?.audioQos, AUDIO_TRAFFIC_CLASS)
            val peer = packet.socketAddress as InetSocketAddress
            if (peer == current.audioPeer) continue
            synchronized(lock) {
                current.audioPeer = peer
                startAudioIfReady(current)
            }
        }
    }

    /** Must hold [lock]. */
    private fun startAudioIfReady(current: Session) {
        val announcement = current.announcement ?: return
        if (current !== session || current.audioStarted || !current.playing || current.audioPeer == null) return
        current.audioStarted = true
        runOnMediaThread {
            if (session !== current) return@runOnMediaThread
            // Sound is worth losing, the picture is not: a failure here leaves the stream up.
            val layout = announcement.audioLayout.let { if (video.favorsQuality()) it.richer() else it }
            val encoder = OpusEncoder(layout)
            current.encoder = encoder
            val samples = announcement.audioPacketMs * SAMPLES_PER_MS
            val key = current.key.takeIf { announcement.encryptAudio }
            val sink = audioSink(current, encoder, layout, samples, AudioPacketizer(announcement.audioPacketMs, key, current.keyId))
            if (audio.start(samples, sink)) {
                log("audio started: ${layout.channels} channels, ${announcement.audioPacketMs} ms")
            } else {
                log("streaming without audio")
            }
        }
    }

    private fun audioSink(
        current: Session,
        encoder: OpusEncoder,
        layout: AudioLayout,
        samples: Int,
        packetizer: AudioPacketizer,
    ): PcmSink {
        // The tablet's sound is stereo; surround clients get it on their front speakers.
        val spread = if (layout.channels > 2) ShortArray(samples * layout.channels) else null
        val encoded = ByteArray(1400)
        return PcmSink { stereo ->
            val socket = audioSocket
            val peer = current.audioPeer
            if (session !== current || socket == null || peer == null) return@PcmSink
            val input = spread?.also { out ->
                for (i in 0 until samples) {
                    out[i * layout.channels] = stereo[i * 2]
                    out[i * layout.channels + 1] = stereo[i * 2 + 1]
                }
            } ?: stereo
            val length = encoder.encode(input, samples, encoded)
            if (length <= 0) return@PcmSink
            packetizer.packetize(encoded, length) { data ->
                if (datagramFilter()) {
                    try {
                        socket.send(DatagramPacket(data, data.size, peer))
                    } catch (e: IOException) {
                        // A lost audio packet is not worth a log line every few milliseconds.
                    }
                }
            }
        }
    }

    // ---- Control ----

    private fun startControlThread() {
        val ready = CountDownLatch(1)
        var failure: Throwable? = null
        controlThread = thread(name = "stream-control") {
            val enet = try {
                EnetHost(ports.control)
            } catch (e: Throwable) {
                failure = e
                ready.countDown()
                return@thread
            }
            ready.countDown()
            enet.use { controlLoop(it) }
        }
        ready.await()
        failure?.let { throw it }
    }

    private fun controlLoop(enet: EnetHost) {
        while (true) {
            val stopping = !running
            while (true) (controlTasks.poll() ?: break)(enet)
            if (stopping) {
                enet.service(10) // sends the goodbye still queued
                break
            }
            val event = enet.service(5)
            val current = session
            try {
                handleControl(enet, event, current)
            } catch (e: RuntimeException) {
                log("control message failed: $e")
            }
            if (current != null && current.controlPeer == 0L &&
                System.nanoTime() - current.createdAt > CONNECT_TIMEOUT_NANOS
            ) {
                end(current, "the client never connected", notifyClient = false)
            }
            if (current != null) report(current)
        }
    }

    private fun handleControl(enet: EnetHost, event: Int, current: Session?) {
        when {
            event == EnetHost.CONNECT -> acceptControl(enet, current)
            event == EnetHost.DISCONNECT && current != null && enet.peer == current.controlPeer -> {
                current.controlPeer = 0
                end(current, "the client disconnected", notifyClient = false)
            }
            event == EnetHost.RECEIVE && current != null && enet.peer == current.controlPeer ->
                receiveControl(current, enet.buffer, enet.length)
        }
    }

    /** Lets the bitrate follow the network, and tells how the stream is going. */
    private fun report(current: Session) {
        val frames = current.framesSent
        if (frames == 0) return
        val now = System.nanoTime()
        val bytes = current.bytesSent
        if (current.statsAt == 0L) {
            current.statsAt = now
            current.statsFrames = frames
            current.statsBytes = bytes
            current.reportedAt = now
            current.reportedFrames = frames
            current.reportedBytes = bytes
            if (video.adaptsBitrate()) current.bitrate = BitrateController(now)
            return
        }
        current.bitrate?.update(now, frames)?.let { percent ->
            log("using $percent% of the requested bitrate")
            video.setBitratePercent(percent)
        }

        val sinceStats = now - current.statsAt
        if (sinceStats >= STATS_NANOS) {
            val config = current.announcement?.video ?: return
            val seconds = sinceStats / 1e9
            onStats(
                StreamStats(
                    config.width,
                    config.height,
                    config.codec,
                    ((frames - current.statsFrames) / seconds).roundToInt(),
                    ((bytes - current.statsBytes) * 8 / seconds / 1000).roundToInt(),
                    current.videoEncryption != null,
                    current.bitrate?.percent ?: 100,
                    current.repairedFrames,
                    current.lostFrames,
                ),
            )
            current.statsAt = now
            current.statsFrames = frames
            current.statsBytes = bytes
        }

        // Every few seconds, for the log: what to look at when it stutters.
        val elapsed = now - current.reportedAt
        if (elapsed < REPORT_NANOS) return
        val seconds = elapsed / 1e9
        val fps = ((frames - current.reportedFrames) / seconds).roundToInt()
        val kbits = ((bytes - current.reportedBytes) * 8 / seconds / 1000).roundToInt()
        val asked = current.keyFramesAsked - current.reportedKeyFrames
        val latencyTotal = current.latencyTotal
        val latencyFrames = current.latencyFrames
        val timed = latencyFrames - current.reportedLatencyFrames
        val delay = if (timed > 0) (latencyTotal - current.reportedLatencyTotal) / timed / 10.0 else null
        log(
            "sending $fps fps, $kbits kbit/s, $asked key frames asked for, " +
                (delay?.let { "${(it * 10).roundToInt() / 10.0} ms from capture to network, " } ?: "") +
                "${current.repairedFrames} frames repaired and ${current.lostFrames} lost so far" +
                (current.framesUnsent.takeIf { it > 0 }?.let { ", $it not fully sent" } ?: ""),
        )
        current.reportedAt = now
        current.reportedFrames = frames
        current.reportedBytes = bytes
        current.reportedKeyFrames = current.keyFramesAsked
        current.reportedLatencyTotal = latencyTotal
        current.reportedLatencyFrames = latencyFrames
    }

    /** What the client says, big-endian, about a block that arrived with packets missing. */
    private fun receiveLossReport(current: Session, message: ByteArray) {
        if (message.size < 4 + LOSS_REPORT) return
        val report = ByteBuffer.wrap(message, 4, message.size - 4).slice()
        val frame = report.getInt(0)
        fun count(at: Int) = report.getShort(at).toInt() and 0xFFFF
        val expected = count(10)
        val received = count(14) + count(16) // data and parity
        if (received < expected) {
            current.lostFrames++
            current.bitrate?.onLostFrame()
        } else {
            if (frame != current.lastRepaired) {
                if (current.repairedFrames == 0) log("the client is losing packets")
                current.lastRepaired = frame
                current.repairedFrames++
            }
            current.bitrate?.onRepairedFrame(frame)
        }
    }

    private fun acceptControl(enet: EnetHost, current: Session?) {
        val flags = current?.announcement?.clientFlags
        if (current == null || flags == null || current.controlPeer != 0L ||
            enet.address(enet.peer) != current.client ||
            (flags and SESSION_ID_FLAG != 0 && enet.connectData != current.connectData)
        ) {
            enet.disconnect(enet.peer)
            return
        }
        current.controlPeer = enet.peer
        log("control channel connected")
        val video = current.announcement?.video ?: return
        current.inputStarted = true
        deliverInput { input.startSession(video.width, video.height) }
    }

    private fun receiveControl(current: Session, buffer: ByteArray, length: Int) {
        val message = current.crypto.decrypt(buffer, length)
        if (message == null || message.size < 2) {
            log("ignoring an unreadable control message")
            return
        }
        when (ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN).getShort(0).toInt()) {
            REQUEST_IDR, INVALIDATE_REFERENCES -> {
                current.keyFramesAsked++
                current.bitrate?.onLostFrame()
                video.requestKeyFrame()
            }
            TERMINATION -> end(current, "the client quit", notifyClient = false)
            FRAME_FEC_STATUS -> receiveLossReport(current, message)
            INPUT_DATA -> {
                if (!current.inputStarted || message.size <= 4) return
                val event = InputParser.parse(message, 4, message.size - 4) ?: return
                deliverInput { input.onEvent(event) }
            }
            // Pings, start messages and statistics need no answer.
        }
    }

    /** A failure to control the host must not take the stream down. */
    private fun deliverInput(action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            log("input failed: $e")
        }
    }

    /** Tells the client the host ended the stream on purpose. */
    private fun terminationMessage(): ByteArray {
        val message = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        message.putShort(TERMINATION.toShort())
        message.putShort(4)
        message.order(ByteOrder.BIG_ENDIAN).putInt(GRACEFUL_TERMINATION)
        return message.array()
    }

    private companion object {
        const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        const val PEN_TOUCH_EVENTS = 0x01
        const val ENCRYPT_CONTROL = 0x01
        const val ENCRYPT_VIDEO = 0x02
        const val ENCRYPT_AUDIO = 0x04
        const val SAMPLES_PER_MS = 48
        const val SESSION_ID_FLAG = 0x02
        const val REQUEST_IDR = 0x0302
        const val INVALIDATE_REFERENCES = 0x0301
        const val INPUT_DATA = 0x0206
        const val TERMINATION = 0x0109
        const val FRAME_FEC_STATUS = 0x5502
        const val LOSS_REPORT = 21
        const val GRACEFUL_TERMINATION = 0x80030023.toInt()
        // CS5 and CS6, the values Sunshine uses.
        const val VIDEO_TRAFFIC_CLASS = 40 shl 2
        const val AUDIO_TRAFFIC_CLASS = 48 shl 2
        const val PACKETS_PER_BURST = 64
        const val BURST_PAUSE_NANOS = 1_000_000L
        val STATS_NANOS = TimeUnit.SECONDS.toNanos(1)
        val REPORT_NANOS = TimeUnit.SECONDS.toNanos(10)
        val CONNECT_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(20)
        val random = SecureRandom()
    }
}
