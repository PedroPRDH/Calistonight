// SPDX-License-Identifier: GPL-3.0-only
// Routes and serverinfo fields adapted from NvHttpServer.java of moonlight-host-android
// (c) Rasul Nurmamedow, GPL-3.0, which mirrors Sunshine's nvhttp.cpp.
package io.github.pedroprdh.calistonight.nvhttp

import io.github.pedroprdh.calistonight.crypto.Hex
import io.github.pedroprdh.calistonight.crypto.HostIdentity
import io.github.pedroprdh.calistonight.crypto.PairedClients
import io.github.pedroprdh.calistonight.pairing.PairingService
import io.github.pedroprdh.calistonight.pairing.PinBroker
import io.github.pedroprdh.calistonight.pairing.Xml
import java.io.Closeable
import java.net.Inet4Address
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class HostConfig(
    val hostName: String,
    val appName: String = "Desktop",
    val httpPort: Int = DEFAULT_HTTP_PORT,
    val httpsPort: Int = DEFAULT_HTTPS_PORT,
) {
    companion object {
        const val DEFAULT_HTTP_PORT = 47989
        const val DEFAULT_HTTPS_PORT = 47984
    }
}

/**
 * The GameStream "nvhttp" API: what Moonlight talks to before streaming.
 * HTTP serves serverinfo and pairing; HTTPS (mutual TLS) serves paired clients only.
 */
class NvHttpServer(
    private val identity: HostIdentity,
    private val clients: PairedClients,
    private val pins: PinBroker,
    private val config: HostConfig,
    private val launcher: LaunchHandler = LaunchHandler.Unavailable,
    private val log: (String) -> Unit = {},
) : Closeable {
    private val pairing = PairingService(identity, clients, pins, log)
    private val executor = ThreadPoolExecutor(
        0, 16, 30, TimeUnit.SECONDS, SynchronousQueue(),
    ) { task -> Thread(task, "nvhttp-request").apply { isDaemon = true } }
    private val http = HttpServer(config.httpPort, null, executor, log, ::route)
    private val https = HttpServer(config.httpsPort, tlsContext(), executor, log, ::route)

    /** Actual ports, which differ from the configured ones only when those are 0. */
    val httpPort: Int get() = http.port
    val httpsPort: Int get() = https.port

    /** @throws java.io.IOException if a port is already in use. */
    fun start() {
        try {
            http.start()
            https.start()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    override fun close() {
        http.close()
        https.close()
        pins.cancelPending()
        executor.shutdown()
    }

    private fun route(request: HttpRequest): HttpResponse {
        val paired = request.secure && clients.contains(request.peerCertificate)
        // As in Sunshine, unpaired clients get nothing over HTTPS; Moonlight then retries over HTTP.
        if (request.secure && !paired) {
            return HttpResponse.xml(Xml.error(401, "The client is not authorized"))
        }
        val address = request.remoteAddress.hostAddress.orEmpty()
        log("${if (request.secure) "HTTPS" else "HTTP"} ${request.path} from $address")
        return when (request.path) {
            "/serverinfo" -> serverInfo(request, paired)
            "/pair" -> HttpResponse.xml(
                pairing.handle(request.query, request.secure, request.peerCertificate, address),
            )
            "/unpair" -> {
                request.query["uniqueid"]?.let { pairing.abort(it, address) }
                HttpResponse.xml(Xml.ok())
            }
            else -> if (paired) routePaired(request) else HttpResponse.empty(404)
        }
    }

    private fun routePaired(request: HttpRequest): HttpResponse = when (request.path) {
        "/applist" -> HttpResponse.xml(
            Xml.ok(
                "<App>" + Xml.element("IsHdrSupported", 0) + Xml.element("AppTitle", config.appName) +
                    Xml.element("ID", 1) + "</App>",
            ),
        )
        "/launch" -> launch(request, "gamesession")
        "/resume" -> launch(request, "resume")
        "/cancel" -> {
            launcher.cancel()
            HttpResponse.xml(Xml.ok(Xml.element("cancel", 1)))
        }
        else -> HttpResponse.empty(404)
    }

    private fun launch(request: HttpRequest, resultElement: String): HttpResponse {
        fun refuse(code: Int, message: String) =
            HttpResponse.xml(Xml.error(code, message, Xml.element(resultElement, 0)))

        val key = request.query["rikey"]?.takeIf { it.length == 32 }?.let { Hex.decodeOrNull(it) }
            ?: return refuse(400, "Missing or invalid session key")
        val keyId = request.query["rikeyid"]?.toLongOrNull()?.toInt() ?: 0
        val port = try {
            launcher.launch(LaunchRequest(key, request.remoteAddress, keyId))
        } catch (e: LaunchException) {
            return refuse(503, e.message.orEmpty())
        }
        // The address the client reached us on, so it works on any interface.
        val address = request.localAddress.hostAddress.orEmpty().substringBefore('%')
        val host = if (':' in address) "[$address]" else address
        return HttpResponse.xml(
            Xml.ok(Xml.element("sessionUrl0", "rtsp://$host:$port") + Xml.element(resultElement, 1)),
        )
    }

    private fun serverInfo(request: HttpRequest, paired: Boolean): HttpResponse {
        val localIp = (request.localAddress as? Inet4Address)?.hostAddress ?: "127.0.0.1"
        val fields = listOf(
            "hostname" to config.hostName,
            "appversion" to "7.1.431.-1", // the negative last number identifies a Sunshine-like host
            "GfeVersion" to "3.23.0.74",
            "uniqueid" to identity.uniqueId,
            "HttpsPort" to httpsPort,
            "ExternalPort" to httpPort,
            "MaxLumaPixelsHEVC" to if (launcher.offersHevc) MAX_LUMA_PIXELS_HEVC else 0,
            "mac" to "00:00:00:00:00:00",
            "LocalIP" to localIp,
            "ServerCodecModeSupport" to if (launcher.offersHevc) CODEC_H264 or CODEC_HEVC else CODEC_H264,
            "PairStatus" to if (paired) 1 else 0,
            "currentgame" to if (launcher.isStreaming) 1 else 0, // the ID in /applist
            "state" to if (launcher.isStreaming) "SUNSHINE_SERVER_BUSY" else "SUNSHINE_SERVER_FREE",
        )
        return HttpResponse.xml(Xml.ok(fields.joinToString("") { (name, value) -> Xml.element(name, value) }))
    }

    private fun tlsContext(): SSLContext {
        val password = "calistonight".toCharArray() // only guards the in-memory store
        val keys = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("host", identity.privateKey, password, arrayOf(identity.certificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keys, password) }
            .keyManagers
        return SSLContext.getInstance("TLS").apply {
            init(keyManagers, arrayOf<TrustManager>(AnyClientCertificate), SecureRandom())
        }
    }

    /**
     * Client certificates are self-signed, so there is no chain to validate. TLS still proves the
     * client holds the private key, and [route] authorizes each request against [PairedClients].
     */
    private object AnyClientCertificate : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) =
            throw UnsupportedOperationException("Server side only")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private companion object {
        const val CODEC_H264 = 0x0001
        const val CODEC_HEVC = 0x0100
        const val MAX_LUMA_PIXELS_HEVC = 1_869_449_984 // what Sunshine reports
    }
}
