// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.nvhttp

import java.net.InetAddress

/** What a paired client sends with /launch or /resume. */
class LaunchRequest(
    /** AES key of the session (`rikey`); secret. */
    val key: ByteArray,
    val clientAddress: InetAddress,
    /** `rikeyid`: seeds the IV of encrypted audio. */
    val keyId: Int = 0,
)

/** A refusal whose message Moonlight shows to the user. */
class LaunchException(message: String) : Exception(message)

/** The streaming side of the host, as seen by the HTTP API. */
interface LaunchHandler {
    val isStreaming: Boolean

    /** Whether clients may ask for HEVC besides H.264. */
    val offersHevc: Boolean get() = false

    /**
     * Prepares a session for the client, replacing any other.
     * @return the TCP port of the RTSP server.
     * @throws LaunchException if streaming is not possible now.
     */
    fun launch(request: LaunchRequest): Int

    fun cancel()

    /** For a host that only pairs. */
    object Unavailable : LaunchHandler {
        override val isStreaming = false
        override fun launch(request: LaunchRequest): Int =
            throw LaunchException("Video streaming is not available on this host")
        override fun cancel() = Unit
    }
}
