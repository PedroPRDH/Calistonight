// SPDX-License-Identifier: GPL-3.0-only
// Handshake adapted from MoonlightSession.java of moonlight-host-android (c) Rasul
// Nurmamedow, GPL-3.0, which follows Sunshine's rtsp.cpp.
package io.github.pedroprdh.calistonight.stream

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** One request of the RTSP dialect of GameStream: one request per TCP connection. */
internal class RtspRequest(
    val method: String,
    val target: String,
    val sequence: String,
    val body: String,
) {
    companion object {
        private const val MAX_LINE = 4096
        private const val MAX_HEADERS = 64
        private const val MAX_BODY = 64 * 1024

        fun read(input: InputStream): RtspRequest? {
            val requestLine = readLine(input) ?: return null
            var sequence = "0"
            var contentLength = 0
            var headers = 0
            while (true) {
                val line = readLine(input) ?: return null
                if (line.isEmpty()) break
                if (++headers > MAX_HEADERS) throw IOException("Too many headers")
                val name = line.substringBefore(':').trim().lowercase()
                val value = line.substringAfter(':', "").trim()
                if (name == "cseq") sequence = value.filter { it in '0'..'9' }.take(9).ifEmpty { "0" }
                if (name == "content-length") contentLength = value.toIntOrNull() ?: -1
            }
            if (contentLength !in 0..MAX_BODY) throw IOException("Invalid Content-Length")
            val body = ByteArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val count = input.read(body, read, contentLength - read)
                if (count < 0) throw IOException("Truncated body")
                read += count
            }
            val parts = requestLine.split(' ')
            return RtspRequest(parts[0], parts.getOrElse(1) { "" }, sequence, String(body, Charsets.UTF_8))
        }

        private fun readLine(input: InputStream): String? {
            val line = ByteArrayOutputStream()
            while (true) {
                val byte = input.read()
                if (byte < 0) return if (line.size() == 0) null else line.toString("US-ASCII")
                if (byte == '\n'.code) return line.toString("US-ASCII")
                if (byte != '\r'.code) line.write(byte)
                if (line.size() > MAX_LINE) throw IOException("Line too long")
            }
        }
    }
}

/** The stream parameters of an ANNOUNCE. */
internal class Announcement(
    val video: VideoConfig,
    val packetSize: Int,
    val minParity: Int,
    val encryptionFlags: Int,
    val clientFlags: Int,
    val audioLayout: AudioLayout,
    val audioPacketMs: Int,
    val encryptAudio: Boolean,
    /** 1 from decoders that stall on more; 0 leaves it to the host. */
    val referenceFrames: Int,
    /** Non-zero when the client wants the packets marked for priority on the network. */
    val videoQos: Int,
    val audioQos: Int,
) {
    companion object {
        /** Colour space in the upper bits (0 is BT.601, then 709 and 2020), full range in bit 0. */
        private fun color(mode: Int): VideoColor? =
            // BT.2020 is for HDR, which this host does not send.
            if (mode < 0) null else VideoColor(bt709 = mode shr 1 != 0, fullRange = mode and 1 != 0)

        /** @return null if the client asked for something this host cannot do. */
        fun parse(sdp: String): Announcement? {
            val attributes = sdp.lineSequence()
                .filter { it.startsWith("a=") && ':' in it }
                .associate { it.substring(2).substringBefore(':') to it.substringAfter(':').trim() }
            fun number(name: String, default: Int = -1) = attributes[name]?.toIntOrNull() ?: default

            val width = number("x-nv-video[0].clientViewportWd")
            val height = number("x-nv-video[0].clientViewportHt")
            val fps = number("x-nv-video[0].maxFPS")
            val bitrate = number("x-nv-vqos[0].bw.maximumBitrateKbps")
            val packetSize = number("x-nv-video[0].packetSize")
            val format = number("x-nv-vqos[0].bitStreamFormat", 0)
            if (width !in 128..4096 || height !in 128..4096 || fps !in 1..240) return null
            val codec = VideoCodec.entries.getOrNull(format) // 0 is H.264, 1 is HEVC
            if (bitrate <= 0 || packetSize !in 200..1500 || codec == null) return null

            val channels = number("x-nv-audio.surround.numChannels", 2)
            val audioLayout = AudioLayout.ALL.find { it.channels == channels } ?: return null
            val audioPacketMs = number("x-nv-aqos.packetDuration", 5)
            if (audioPacketMs != 5 && audioPacketMs != 10) return null
            val encryption = number("x-ss-general.encryptionEnabled", 0)

            return Announcement(
                VideoConfig(width, height, fps, bitrate, codec, color(number("x-nv-video[0].encoderCscMode"))),
                packetSize,
                number("x-nv-vqos[0].fec.minRequiredFecPackets", 0).coerceIn(0, 16),
                encryption,
                number("x-ml-general.featureFlags", 0),
                audioLayout,
                audioPacketMs,
                // Clients that opted in say so in either of two places.
                encryption and 0x04 != 0 || number("x-nv-general.featureFlags", 0) and 0x20 != 0,
                number("x-nv-video[0].maxNumReferenceFrames", 0),
                number("x-nv-vqos[0].qosTrafficType", 0),
                number("x-nv-aqos.qosTrafficType", 0),
            )
        }
    }
}
