package com.cligga.cliggachat.data.crypto

import com.cligga.cliggachat.common.constants.Constants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object Crypto {
    suspend fun encryptAesGcm(keyBytes: ByteArray, plainText: ByteArray, aad: ByteArray? = null): ByteArray =
        withContext(Dispatchers.Default) {
            val key = SecretKeySpec(keyBytes, "AES")
            val iv = ByteArray(Constants.GCM_IV_LENGTH)
            Constants.secureRandom.nextBytes(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(Constants.GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.ENCRYPT_MODE, key, spec)
            aad?.let { cipher.updateAAD(it) }
            val ciphertext = cipher.doFinal(plainText)
            return@withContext iv + ciphertext
        }

    suspend fun decryptAesGcm(keyBytes: ByteArray, ivPlusCiphertext: ByteArray, aad: ByteArray? = null): ByteArray =
        withContext(Dispatchers.Default) {
            if (ivPlusCiphertext.size < Constants.GCM_IV_LENGTH + 16) throw IllegalArgumentException(
                "ciphertext too short"
            )
            val iv = ivPlusCiphertext.copyOfRange(0, Constants.GCM_IV_LENGTH)
            val ct = ivPlusCiphertext.copyOfRange(Constants.GCM_IV_LENGTH, ivPlusCiphertext.size)
            val key = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(Constants.GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            aad?.let { cipher.updateAAD(it) }
            return@withContext cipher.doFinal(ct)
        }
}