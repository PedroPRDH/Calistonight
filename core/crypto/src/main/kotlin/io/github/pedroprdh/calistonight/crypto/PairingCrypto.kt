// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.crypto

import java.security.Key
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECKey
import java.security.interfaces.RSAKey
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * The primitives of the GameStream pairing handshake. The algorithms (including AES-ECB) are
 * dictated by the protocol: the client side is moonlight-common-c `Pairing.c`.
 */
object PairingCrypto {
    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    fun sha256(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach(digest::update)
        return digest.digest()
    }

    /** AES-128 key = first 16 bytes of SHA-256(salt || PIN). */
    fun deriveAesKey(salt: ByteArray, pin: String): ByteArray =
        sha256(salt, pin.toByteArray(Charsets.UTF_8)).copyOf(16)

    fun aesEncrypt(key: ByteArray, data: ByteArray): ByteArray = aes(Cipher.ENCRYPT_MODE, key, data)

    fun aesDecrypt(key: ByteArray, data: ByteArray): ByteArray = aes(Cipher.DECRYPT_MODE, key, data)

    private fun aes(mode: Int, key: ByteArray, data: ByteArray): ByteArray {
        require(data.isNotEmpty() && data.size % 16 == 0) { "Data must be a multiple of 16 bytes" }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }

    fun sign(key: PrivateKey, data: ByteArray): ByteArray =
        Signature.getInstance(signatureAlgorithm(key)).run {
            initSign(key)
            update(data)
            sign()
        }

    fun verify(key: PublicKey, data: ByteArray, signature: ByteArray): Boolean = try {
        Signature.getInstance(signatureAlgorithm(key)).run {
            initVerify(key)
            update(data)
            verify(signature)
        }
    } catch (e: java.security.SignatureException) {
        false
    }

    /** Moonlight clients use RSA by default and may use ECDSA, with a digest matching the curve. */
    private fun signatureAlgorithm(key: Key): String = when (key) {
        is RSAKey -> "SHA256withRSA"
        is ECKey -> {
            val bits = key.params.curve.field.fieldSize
            when {
                bits > 384 -> "SHA512withECDSA"
                bits > 256 -> "SHA384withECDSA"
                else -> "SHA256withECDSA"
            }
        }
        else -> throw IllegalArgumentException("Unsupported client key type: ${key.algorithm}")
    }
}
