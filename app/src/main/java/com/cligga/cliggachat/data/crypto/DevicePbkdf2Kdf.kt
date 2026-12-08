package com.cligga.cliggachat.data.crypto

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class DevicePbkdf2Kdf(
    val iterations: Int = 200_000,
    val keyLength: Int = 32
) {

    fun derive(password: CharArray, salt: ByteArray, outputLen: Int = keyLength): ByteArray {
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val spec = PBEKeySpec(password, salt, iterations, outputLen * 8)
            return factory.generateSecret(spec).encoded
        } finally {
            password.fill('\u0000')
        }
    }
}
