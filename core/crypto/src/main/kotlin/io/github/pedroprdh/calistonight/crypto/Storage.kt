// SPDX-License-Identifier: GPL-3.0-only
// The on-disk layout follows HostIdentity.java from moonlight-host-android
// (c) Rasul Nurmamedow, GPL-3.0.
package io.github.pedroprdh.calistonight.crypto

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/** The host's long-lived identity: what clients remember after pairing. */
class HostIdentity(
    val uniqueId: String,
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val certificatePem: ByteArray,
)

object IdentityStore {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Loads the identity from [directory], creating it on first use (takes a few seconds). */
    @Synchronized
    fun loadOrCreate(directory: File): HostIdentity {
        val keyFile = File(directory, "host.key")
        val certFile = File(directory, "host.crt")
        val idFile = File(directory, "uniqueid")
        if (keyFile.isFile && certFile.isFile && idFile.isFile) {
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val pem = certFile.readBytes()
            return HostIdentity(idFile.readText().trim(), key, Certificates.parse(pem), pem)
        }

        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create $directory")
        val random = SecureRandom()
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, random) }.generateKeyPair()
        val name = X500Name("CN=calistonight")
        val now = System.currentTimeMillis()
        val builder = JcaX509v3CertificateBuilder(
            name, BigInteger(63, random), Date(now - DAY_MS), Date(now + 20 * 365 * DAY_MS), name, keys.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keys.private)
        val certificate = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        val pem = Certificates.toPem(certificate)
        val uniqueId = Hex.encode(PairingCrypto.randomBytes(8)).uppercase()

        keyFile.writeAtomically(keys.private.encoded)
        certFile.writeAtomically(pem)
        idFile.writeAtomically(uniqueId.toByteArray(Charsets.US_ASCII))
        return HostIdentity(uniqueId, keys.private, Certificates.parse(pem), pem)
    }
}

data class PairedClient(val fingerprint: String, val name: String)

/** Certificates of the clients that completed PIN pairing. */
class PairedClients(private val directory: File, private val onChange: () -> Unit = {}) {
    @Synchronized
    fun contains(certificate: X509Certificate?): Boolean =
        certificate != null && File(directory, "${Certificates.fingerprint(certificate)}.pem").isFile

    @Synchronized
    fun add(certificate: X509Certificate, name: String) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create $directory")
        val fingerprint = Certificates.fingerprint(certificate)
        File(directory, "$fingerprint.name").writeAtomically(name.toByteArray(Charsets.UTF_8))
        File(directory, "$fingerprint.pem").writeAtomically(Certificates.toPem(certificate))
        onChange()
    }

    @Synchronized
    fun list(): List<PairedClient> = directory.listFiles().orEmpty()
        .filter { it.name.endsWith(".pem") }
        .map { file ->
            val fingerprint = file.name.removeSuffix(".pem")
            val nameFile = File(directory, "$fingerprint.name")
            PairedClient(fingerprint, if (nameFile.isFile) nameFile.readText() else "Moonlight")
        }
        .sortedBy { it.name }

    /** Forgets one client; [fingerprint] is as [list] gives it. */
    @Synchronized
    fun remove(fingerprint: String) {
        val files = directory.listFiles().orEmpty()
        files.filter { it.name == "$fingerprint.pem" || it.name == "$fingerprint.name" }.forEach { it.delete() }
        onChange()
    }

    @Synchronized
    fun removeAll() {
        directory.listFiles()?.forEach { it.delete() }
        onChange()
    }
}

private fun File.writeAtomically(data: ByteArray) {
    val temporary = File(parentFile, "$name.tmp")
    temporary.writeBytes(data)
    if (!temporary.renameTo(this)) throw IOException("Cannot write $this")
}
