package com.cligga.cliggachat.data.crypto

import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject


class CryptoService @Inject constructor() {

    private val rng = SecureRandom()

    // Explicit BC provider from your bcprov dependency
    private val bcProvider = BouncyCastleProvider()

    fun generateEphemeralKeyPair(): KeyPair {
        // P-256 / secp256r1
        val kpg = KeyPairGenerator.getInstance("EC", bcProvider)
        kpg.initialize(ECGenParameterSpec("secp256r1"), rng)
        return kpg.generateKeyPair()
    }

    fun publicKeyToBytes(pub: PublicKey): ByteArray = pub.encoded

    fun bytesToPublicKey(encoded: ByteArray): PublicKey {
        val kf = KeyFactory.getInstance("EC", bcProvider)
        return kf.generatePublic(X509EncodedKeySpec(encoded))
    }

    fun deriveAesKey(myPriv: PrivateKey, peerPub: PublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH", bcProvider)
        ka.init(myPriv)
        ka.doPhase(peerPub, true)
        val shared = ka.generateSecret()

        // HKDF-SHA256 -> 32 bytes (AES-256)
        return hkdfSha256(
            ikm = shared,
            salt = null,
            info = "cliggachat-bt-ecdh-aesgcm".toByteArray(Charsets.UTF_8),
            length = 32
        )
    }

    private fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray?,
        info: ByteArray,
        length: Int
    ): ByteArray {
        val hkdf = HKDFBytesGenerator(SHA256Digest())
        // HKDFParameters(ikm, salt, info): salt may be null
        hkdf.init(HKDFParameters(ikm, salt, info))
        val out = ByteArray(length)
        hkdf.generateBytes(out, 0, out.size)
        return out
    }

    data class GcmEncrypted(val nonce: ByteArray, val ciphertext: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as GcmEncrypted

            if (!nonce.contentEquals(other.nonce)) return false
            if (!ciphertext.contentEquals(other.ciphertext)) return false

            return true
        }

        override fun hashCode(): Int {
            var result = nonce.contentHashCode()
            result = 31 * result + ciphertext.contentHashCode()
            return result
        }
    }

    fun encryptAesGcm(key: ByteArray, plaintext: ByteArray): GcmEncrypted {
        val nonce = ByteArray(12) // 96-bit recommended nonce for GCM
        rng.nextBytes(nonce)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding", bcProvider)
        val spec = GCMParameterSpec(128, nonce) // 128-bit tag
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), spec)

        val ciphertext = cipher.doFinal(plaintext) // includes auth tag at end
        return GcmEncrypted(nonce, ciphertext)
    }

    fun decryptAesGcm(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding", bcProvider)
        val spec = GCMParameterSpec(128, nonce)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), spec)

        return cipher.doFinal(ciphertext) // verifies tag; throws if tampered
    }
    
    /**
     * Generate a SHA-256 fingerprint of a public key for TOFU authentication.
     * The fingerprint is a hex string representation of the hash.
     *
     * @param publicKey The public key to fingerprint
     * @return Hex string of SHA-256 hash (64 characters)
     */
    fun generateFingerprint(publicKey: PublicKey): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(publicKey.encoded)
        return hash.joinToString("") { "%02x".format(it) }
    }
}
