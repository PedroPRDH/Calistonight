// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

import java.io.Closeable
import java.net.InetAddress

/**
 * An ENet server socket (native library `calistonight_enet`). Not thread safe: create, use and
 * close it on one thread.
 */
internal class EnetHost(port: Int) : Closeable {
    private var handle: Long

    /** Bytes of the last [RECEIVE] event, [length] of them. */
    val buffer = ByteArray(16 * 1024)
    private val info = LongArray(2)

    init {
        System.loadLibrary("calistonight_enet")
        handle = nativeCreate(port, PEERS)
        check(handle != 0L) { "UDP port $port is already in use" }
    }

    /** The peer of the last event. */
    val peer: Long get() = info[0]
    val connectData: Int get() = info[1].toInt()
    val length: Int get() = info[1].toInt()

    /** Waits up to [timeoutMs] for one event. */
    fun service(timeoutMs: Int): Int = nativeService(handle, timeoutMs, buffer, info)

    fun send(peer: Long, message: ByteArray): Boolean = nativeSend(handle, peer, message)

    fun disconnect(peer: Long) = nativeDisconnect(handle, peer)

    fun address(peer: Long): InetAddress? = nativePeerAddress(peer)?.let { InetAddress.getByName(it) }

    override fun close() {
        if (handle != 0L) nativeDestroy(handle)
        handle = 0
    }

    private external fun nativeCreate(port: Int, peers: Int): Long
    private external fun nativeService(handle: Long, timeoutMs: Int, buffer: ByteArray, info: LongArray): Int
    private external fun nativeSend(handle: Long, peer: Long, data: ByteArray): Boolean
    private external fun nativeDisconnect(handle: Long, peer: Long)
    private external fun nativePeerAddress(peer: Long): String?
    private external fun nativeDestroy(handle: Long)

    companion object {
        const val CONNECT = 1
        const val DISCONNECT = 2
        const val RECEIVE = 3
        private const val PEERS = 4
    }
}
