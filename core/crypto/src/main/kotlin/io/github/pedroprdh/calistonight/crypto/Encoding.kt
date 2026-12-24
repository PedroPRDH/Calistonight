// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.crypto

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

object Hex {
    private const val DIGITS = "0123456789abcdef"

    fun encode(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            append(DIGITS[(b.toInt() shr 4) and 0xF])
            append(DIGITS[b.toInt() and 0xF])
        }
    }

    fun decodeOrNull(text: String): ByteArray? = try {
        decode(text)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** @throws IllegalArgumentException if [text] is not valid hexadecimal. */
    fun decode(text: String): ByteArray {
        require(text.length % 2 == 0) { "Odd-length hex string" }
        return ByteArray(text.length / 2) { i ->
            val high = Character.digit(text[i * 2], 16)
            val low = Character.digit(text[i * 2 + 1], 16)
            require(high >= 0 && low >= 0) { "Invalid hex digit" }
            ((high shl 4) or low).toByte()
        }
    }
}

object Certificates {
    fun parse(pemOrDer: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(pemOrDer)) as X509Certificate

    fun toPem(certificate: X509Certificate): ByteArray {
        val body = Base64.getMimeEncoder(64, byteArrayOf('\n'.code.toByte()))
            .encodeToString(certificate.encoded)
        return "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n".toByteArray(Charsets.US_ASCII)
    }

    /** SHA-256 of the DER encoding; identifies a paired client. */
    fun fingerprint(certificate: X509Certificate): String =
        Hex.encode(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))
}
