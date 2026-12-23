// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.nvhttp

import io.github.pedroprdh.calistonight.crypto.Certificates
import io.github.pedroprdh.calistonight.crypto.Hex
import io.github.pedroprdh.calistonight.crypto.IdentityStore
import io.github.pedroprdh.calistonight.crypto.PairedClients
import io.github.pedroprdh.calistonight.crypto.PairingCrypto
import io.github.pedroprdh.calistonight.pairing.PinBroker
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class PairingTest {
    private lateinit var directory: File
    private lateinit var server: NvHttpServer
    private lateinit var clients: PairedClients
    private val pins = PinBroker()
    private var typedPin = "1234"

    @Before
    fun setUp() {
        directory = File.createTempFile("calistonight", "").apply { delete(); mkdirs() }
        pins.onChange = { it?.submit(typedPin) }
        startServer()
    }

    @After
    fun tearDown() {
        server.close()
        directory.deleteRecursively()
    }

    private fun startServer() {
        clients = PairedClients(File(directory, "clients"))
        server = NvHttpServer(
            IdentityStore.loadOrCreate(directory), clients, pins,
            HostConfig("Test host", httpPort = 0, httpsPort = 0),
        ).apply { start() }
    }

    @Test
    fun pairsWithRsaClientAndListsApps() {
        val client = Client(rsaKeys(), "SHA256withRSA")
        assertTrue(client.pair("1234"))
        assertTrue(client.secure("/applist").contains("<AppTitle>Desktop</AppTitle>"))
        assertTrue(client.secure("/serverinfo").contains("<PairStatus>1</PairStatus>"))
    }

    @Test
    fun pairsWithEcClient() {
        assertTrue(Client(ecKeys(), "SHA384withECDSA").pair("1234"))
    }

    @Test
    fun wrongPinDoesNotPair() {
        typedPin = "0000"
        val client = Client(rsaKeys(), "SHA256withRSA")
        assertFalse(client.pair("1234"))
        assertTrue(clients.list().isEmpty())
        assertTrue(client.secure("/applist").contains("status_code=\"401\""))
    }

    @Test
    fun pairingSurvivesRestart() {
        val client = Client(rsaKeys(), "SHA256withRSA")
        assertTrue(client.pair("1234"))
        server.close()
        startServer()
        assertTrue(client.secure("/applist").contains("status_code=\"200\""))
        assertEquals(1, clients.list().size)
    }

    @Test
    fun unpairedClientIsRejected() {
        val client = Client(rsaKeys(), "SHA256withRSA")
        assertTrue(client.secure("/applist").contains("status_code=\"401\""))
        assertFalse(client.plain("/applist", expectedStatus = 404).contains("AppTitle"))
        assertTrue(client.plain("/serverinfo").contains("<PairStatus>0</PairStatus>"))
    }

    @Test
    fun outOfOrderRequestIsRejected() {
        val client = Client(rsaKeys(), "SHA256withRSA")
        val response = client.plain("/pair?uniqueid=A&serverchallengeresp=" + "00".repeat(32))
        assertTrue(response.contains("status_code=\"400\""))
    }

    private fun rsaKeys(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun ecKeys(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()

    /** A minimal re-implementation of the client side, mirroring moonlight-common-c. */
    private inner class Client(private val keys: KeyPair, algorithm: String) {
        private val certificate: X509Certificate = run {
            val name = X500Name("CN=NVIDIA GameStream Client")
            val now = System.currentTimeMillis()
            val builder = JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now), Date(now - 60_000), Date(now + 3_600_000), name, keys.public,
            )
            JcaX509CertificateConverter().getCertificate(
                builder.build(JcaContentSignerBuilder(algorithm).build(keys.private)),
            )
        }

        fun pair(pin: String): Boolean {
            val salt = PairingCrypto.randomBytes(16)
            val key = PairingCrypto.deriveAesKey(salt, pin)
            val certHex = Hex.encode(Certificates.toPem(certificate))
            val first = plain("$PAIR&phrase=getservercert&salt=${Hex.encode(salt)}&clientcert=$certHex")
            val serverCertificate = Certificates.parse(Hex.decode(first.tag("plaincert")))

            val challenge = PairingCrypto.randomBytes(16)
            val second = plain("$PAIR&clientchallenge=${Hex.encode(PairingCrypto.aesEncrypt(key, challenge))}")
            val decrypted = PairingCrypto.aesDecrypt(key, Hex.decode(second.tag("challengeresponse")))
            val serverHash = decrypted.copyOfRange(0, 32)
            val serverChallenge = decrypted.copyOfRange(32, 48)

            val secret = PairingCrypto.randomBytes(16)
            val hash = PairingCrypto.sha256(serverChallenge, certificate.signature, secret)
            val third = plain("$PAIR&serverchallengeresp=${Hex.encode(PairingCrypto.aesEncrypt(key, hash))}")
            val serverSecret = Hex.decode(third.tag("pairingsecret"))
            val serverRandom = serverSecret.copyOfRange(0, 16)
            assertTrue(
                PairingCrypto.verify(
                    serverCertificate.publicKey, serverRandom, serverSecret.copyOfRange(16, serverSecret.size),
                ),
            )
            val expected = PairingCrypto.sha256(challenge, serverCertificate.signature, serverRandom)
            if (!expected.contentEquals(serverHash)) {
                plain("/unpair?uniqueid=A")
                return false
            }

            val signed = secret + PairingCrypto.sign(keys.private, secret)
            val fourth = plain("$PAIR&clientpairingsecret=${Hex.encode(signed)}")
            if (fourth.tag("paired") != "1") return false
            return secure("$PAIR&phrase=pairchallenge").tag("paired") == "1"
        }

        fun plain(target: String, expectedStatus: Int = 200): String {
            val connection = URL("http://127.0.0.1:${server.httpPort}$target").openConnection() as HttpURLConnection
            assertEquals(expectedStatus, connection.responseCode)
            val stream = if (expectedStatus == 200) connection.inputStream else connection.errorStream
            return stream?.bufferedReader()?.readText().orEmpty()
        }

        fun secure(target: String): String {
            val connection = URL("https://127.0.0.1:${server.httpsPort}$target").openConnection() as HttpsURLConnection
            connection.sslSocketFactory = tls().socketFactory
            connection.setHostnameVerifier { _, _ -> true }
            return connection.inputStream.bufferedReader().readText()
        }

        private fun tls(): SSLContext {
            val store = KeyStore.getInstance("PKCS12")
            store.load(null, null)
            store.setKeyEntry("client", keys.private, CharArray(0), arrayOf(certificate))
            val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            factory.init(store, CharArray(0))
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            return SSLContext.getInstance("TLS").apply {
                init(factory.keyManagers, arrayOf<TrustManager>(trustAll), null)
            }
        }

        private fun String.tag(name: String): String =
            substringAfter("<$name>", "").substringBefore("</$name>")
    }

    private companion object {
        const val PAIR = "/pair?uniqueid=A&devicename=test"
    }
}
