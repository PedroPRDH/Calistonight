// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.nvhttp

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.cert.X509Certificate
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

internal class HttpRequest(
    val path: String,
    val query: Map<String, String>,
    val secure: Boolean,
    /** Certificate the client proved ownership of in the TLS handshake, if any. */
    val peerCertificate: X509Certificate?,
    val remoteAddress: InetAddress,
    val localAddress: InetAddress,
)

internal class HttpResponse(val status: Int, val contentType: String, val body: ByteArray) {
    companion object {
        fun xml(text: String) = HttpResponse(200, "application/xml", text.toByteArray(Charsets.UTF_8))
        fun empty(status: Int) = HttpResponse(status, "text/plain", ByteArray(0))
    }
}

/** Just enough HTTP/1.1 for Moonlight: one request per connection, with bounded sizes. */
internal class HttpServer(
    private val requestedPort: Int,
    private val tls: SSLContext?,
    private val executor: ExecutorService,
    private val log: (String) -> Unit,
    private val handler: (HttpRequest) -> HttpResponse,
) : Closeable {
    private var server: ServerSocket? = null

    val port: Int get() = server?.localPort ?: requestedPort

    fun start() {
        val socket = if (tls == null) {
            ServerSocket()
        } else {
            (tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply { wantClientAuth = true }
        }
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(requestedPort))
        server = socket
        thread(name = "nvhttp-accept-${socket.localPort}", isDaemon = true) { accept(socket) }
    }

    private fun accept(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (socket.isClosed) return
                log("accept failed: $e")
                Thread.sleep(200)
                continue
            }
            try {
                executor.execute { serve(client) }
            } catch (e: RejectedExecutionException) {
                client.close()
            }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.use {
                client.soTimeout = 10_000
                var peer: X509Certificate? = null
                if (client is SSLSocket) {
                    client.startHandshake()
                    peer = try {
                        client.session.peerCertificates.firstOrNull() as? X509Certificate
                    } catch (e: SSLPeerUnverifiedException) {
                        null
                    }
                }
                val input = BufferedInputStream(client.getInputStream())
                val target = readRequestTarget(input) ?: return
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))
                val response = handler(
                    HttpRequest(path, query, tls != null, peer, client.inetAddress, client.localAddress),
                )
                val head = "HTTP/1.1 ${response.status} ${if (response.status == 200) "OK" else "Error"}\r\n" +
                    "Content-Type: ${response.contentType}\r\n" +
                    "Content-Length: ${response.body.size}\r\n" +
                    "Connection: close\r\n\r\n"
                client.getOutputStream().apply {
                    write(head.toByteArray(Charsets.US_ASCII))
                    write(response.body)
                    flush()
                }
            }
        } catch (e: Exception) {
            log("request from ${client.inetAddress?.hostAddress} failed: $e")
        }
    }

    private fun readRequestTarget(input: InputStream): String? {
        val parts = readLine(input)?.split(' ') ?: return null
        if (parts.size < 3) return null
        var headers = 0
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) return parts[1]
            if (++headers > 64) throw IOException("Too many headers")
        }
    }

    private fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) return null
            if (byte == '\n'.code) return line.toString("US-ASCII")
            if (byte != '\r'.code) line.write(byte)
            // A pairing request carries a whole certificate in its query string.
            if (line.size() > 32 * 1024) throw IOException("Line too long")
        }
    }

    private fun parseQuery(query: String): Map<String, String> = query.split('&')
        .filter { '=' in it }
        .associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

    override fun close() {
        server?.close()
    }
}
