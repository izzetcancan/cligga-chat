package com.cligga.cliggachat.data.crypto.signature

import org.bouncycastle.crypto.AsymmetricCipherKeyPair
import org.bouncycastle.crypto.KeyGenerationParameters
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.SecureRandom

object Ed25519Util {
    private val rng = SecureRandom()

    fun generateKeyPair(): Pair<ByteArray, ByteArray> {
        val keyGen = Ed25519KeyPairGenerator()
        keyGen.init(KeyGenerationParameters(rng, 256))
        val kp: AsymmetricCipherKeyPair = keyGen.generateKeyPair()
        val priv = kp.private as Ed25519PrivateKeyParameters
        val pub = kp.public as Ed25519PublicKeyParameters
        val seed = priv.encoded
        val pubBytes = pub.encoded
        val sk64 = ByteArray(64)
        System.arraycopy(seed, 0, sk64, 0, 32)
        System.arraycopy(pubBytes, 0, sk64, 32, 32)
        return Pair(sk64, pubBytes)
    }

    fun sign(sk64: ByteArray, message: ByteArray): ByteArray {
        val privParams = Ed25519PrivateKeyParameters(sk64, 0)
        val signer = Ed25519Signer()
        signer.init(true, privParams)
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    fun verify(pub32: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        val pubParams = Ed25519PublicKeyParameters(pub32, 0)
        val signer = Ed25519Signer()
        signer.init(false, pubParams)
        signer.update(message, 0, message.size)
        return signer.verifySignature(signature)
    }
}