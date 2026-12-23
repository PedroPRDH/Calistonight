// SPDX-License-Identifier: GPL-3.0-only
// Adapted from the pairing code in NvHttpServer.java of moonlight-host-android
// (c) Rasul Nurmamedow, GPL-3.0, which mirrors Sunshine's nvhttp.cpp.
package io.github.pedroprdh.calistonight.pairing

import io.github.pedroprdh.calistonight.crypto.Certificates
import io.github.pedroprdh.calistonight.crypto.Hex
import io.github.pedroprdh.calistonight.crypto.HostIdentity
import io.github.pedroprdh.calistonight.crypto.PairedClients
import io.github.pedroprdh.calistonight.crypto.PairingCrypto
import java.security.MessageDigest
import java.security.cert.X509Certificate

/**
 * Server side of `/pair`:
 * getservercert, clientchallenge, serverchallengeresp, clientpairingsecret (HTTP), pairchallenge (HTTPS).
 *
 * Sessions are keyed by client address as well as `uniqueid`, because stock Moonlight clients all
 * send the same `uniqueid`.
 */
class PairingService(
    private val identity: HostIdentity,
    private val clients: PairedClients,
    private val pins: PinBroker,
    private val log: (String) -> Unit = {},
    private val pinTimeoutMillis: Long = 3 * 60 * 1000L,
) {
    private enum class Phase { CHALLENGE, CHALLENGE_RESPONSE, CLIENT_SECRET }

    private class Session(
        val clientCertificate: X509Certificate,
        val deviceName: String,
        val aesKey: ByteArray,
    ) {
        var phase = Phase.CHALLENGE
        var serverSecret = ByteArray(0)
        var serverChallenge = ByteArray(0)
        var clientHash = ByteArray(0)
    }

    private val sessions = HashMap<String, Session>()

    /** Handles one `/pair` request and returns the XML response. */
    fun handle(params: Map<String, String>, secure: Boolean, peer: X509Certificate?, address: String): String {
        val uniqueId = params["uniqueid"] ?: return fail("Missing uniqueid")
        val key = "$address/$uniqueId"
        return try {
            when {
                params["phrase"] == "getservercert" -> getServerCert(key, address, params)
                params["phrase"] == "pairchallenge" -> pairChallenge(secure, peer)
                "clientchallenge" in params -> step(key, Phase.CHALLENGE) {
                    clientChallenge(it, Hex.decode(params.getValue("clientchallenge")))
                }
                "serverchallengeresp" in params -> step(key, Phase.CHALLENGE_RESPONSE) {
                    serverChallengeResponse(it, Hex.decode(params.getValue("serverchallengeresp")))
                }
                "clientpairingsecret" in params -> step(key, Phase.CLIENT_SECRET) {
                    clientPairingSecret(it, Hex.decode(params.getValue("clientpairingsecret")))
                }.also { remove(key) }
                else -> fail("Invalid pairing request")
            }
        } catch (e: Exception) {
            log("Pairing with $address failed: $e")
            remove(key)
            fail("Pairing failed")
        }
    }

    /** `/unpair`: the client gave up. Never removes an already paired client. */
    fun abort(uniqueId: String, address: String) {
        remove("$address/$uniqueId")
        pins.pending?.takeIf { it.address == address }?.cancel()
    }

    private fun getServerCert(key: String, address: String, params: Map<String, String>): String {
        remove(key)
        val certificate = Certificates.parse(Hex.decode(params.getValue("clientcert")))
        val salt = Hex.decode(params.getValue("salt"))
        require(salt.size == 16) { "Salt must be 16 bytes" }
        val deviceName = params["devicename"].orEmpty()
            .filter { !it.isISOControl() }.take(64).ifBlank { "Moonlight" }

        // A response without plaincert tells the client that another pairing is in progress.
        val request = pins.open(deviceName, address)
            ?: return Xml.ok(Xml.element("paired", 1))
        log("Waiting for the PIN of $deviceName ($address)")
        val pin = try {
            request.await(pinTimeoutMillis)
        } finally {
            pins.close(request)
        } ?: return fail("Pairing cancelled")

        synchronized(sessions) {
            sessions[key] = Session(certificate, deviceName, PairingCrypto.deriveAesKey(salt, pin))
        }
        return Xml.ok(Xml.element("paired", 1) + Xml.element("plaincert", Hex.encode(identity.certificatePem)))
    }

    private fun clientChallenge(session: Session, encrypted: ByteArray): String {
        val challenge = PairingCrypto.aesDecrypt(session.aesKey, encrypted)
        require(challenge.size == 16) { "Unexpected challenge size" }
        session.serverSecret = PairingCrypto.randomBytes(16)
        session.serverChallenge = PairingCrypto.randomBytes(16)
        val hash = PairingCrypto.sha256(challenge, identity.certificate.signature, session.serverSecret)
        val response = PairingCrypto.aesEncrypt(session.aesKey, hash + session.serverChallenge)
        session.phase = Phase.CHALLENGE_RESPONSE
        return Xml.ok(Xml.element("paired", 1) + Xml.element("challengeresponse", Hex.encode(response)))
    }

    private fun serverChallengeResponse(session: Session, encrypted: ByteArray): String {
        session.clientHash = PairingCrypto.aesDecrypt(session.aesKey, encrypted)
        require(session.clientHash.size == 32) { "Unexpected hash size" }
        val secret = session.serverSecret + PairingCrypto.sign(identity.privateKey, session.serverSecret)
        session.phase = Phase.CLIENT_SECRET
        return Xml.ok(Xml.element("pairingsecret", Hex.encode(secret)) + Xml.element("paired", 1))
    }

    private fun clientPairingSecret(session: Session, payload: ByteArray): String {
        require(payload.size > 16) { "Client pairing secret too short" }
        val secret = payload.copyOfRange(0, 16)
        val signature = payload.copyOfRange(16, payload.size)
        val expected = PairingCrypto.sha256(session.serverChallenge, session.clientCertificate.signature, secret)
        val pinMatches = MessageDigest.isEqual(expected, session.clientHash)
        val ownsKey = PairingCrypto.verify(session.clientCertificate.publicKey, secret, signature)
        val paired = pinMatches && ownsKey
        if (paired) {
            clients.add(session.clientCertificate, session.deviceName)
            log("Paired with ${session.deviceName}")
        } else {
            log("Pairing rejected (PIN matches: $pinMatches, signature valid: $ownsKey)")
        }
        return Xml.ok(Xml.element("paired", if (paired) 1 else 0))
    }

    /** Proves over mutual TLS that the client holds the key it paired with. */
    private fun pairChallenge(secure: Boolean, peer: X509Certificate?): String =
        Xml.ok(Xml.element("paired", if (secure && clients.contains(peer)) 1 else 0))

    /** Runs one phase. Anything out of order ends the session. */
    private fun step(key: String, expected: Phase, block: (Session) -> String): String {
        val session = synchronized(sessions) { sessions[key] } ?: return fail("No pairing in progress")
        return synchronized(session) {
            if (session.phase != expected) {
                remove(key)
                fail("Out of order pairing request")
            } else {
                block(session)
            }
        }
    }

    private fun remove(key: String) {
        synchronized(sessions) { sessions.remove(key) }
    }

    private fun fail(message: String): String = Xml.error(400, message, Xml.element("paired", 0))
}
