package com.cligga.cliggachat.common.helper

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import com.cligga.cliggachat.common.constants.Constants
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/* Keystore manager: generate AES key in AndroidKeyStore and use it to encrypt/decrypt blobs.
   We use AES/GCM and call cipher.doFinal for encryption; the key is non-exportable. */
class KeystoreManager(private val context: Context) {
    private val keyStore: KeyStore = KeyStore.getInstance(Constants.KEYSTORE_PROVIDER).apply { load(null) }

    @RequiresApi(Build.VERSION_CODES.P)
    fun ensureDeviceKeyExist(alias: String = Constants.DEVICE_WRAP_KEY_ALIAS) {
        if (!keyStore.containsAlias(alias)) {
            val kpg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Constants.KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                // We do not require user authentication (Password only)
                .setUserAuthenticationRequired(false)
                // StrongBox if available
                .setIsStrongBoxBacked(false)
                .setKeySize(Constants.AES_KEY_SIZE)
                .build()
            kpg.init(spec)
            kpg.generateKey()
        }
    }

    fun ensureAttemptHmacKeyExists(alias: String = Constants.ATTEMPT_HMAC_KEY_ALIAS) {
        if (!keyStore.containsAlias(alias)) {
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, Constants.KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY).build()
            kg.init(spec)
            kg.generateKey()
        }
    }

    fun hmacSha256(data: ByteArray, alias: String = Constants.ATTEMPT_HMAC_KEY_ALIAS): ByteArray {
        ensureAttemptHmacKeyExists(alias)
        val key = getSecretKey(alias)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(data)
    }

    fun ensureBiometricKeyExist(alias: String = Constants.BIOMETRIC_WRAP_KEY_ALIAS) {
        if (!keyStore.containsAlias(alias)) {
            val kpg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Constants.KEYSTORE_PROVIDER)
            val builder = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(Constants.AES_KEY_SIZE)
                .setUserAuthenticationRequired(true)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            } else {
                @Suppress("DEPRECATION")
                builder.setUserAuthenticationValidityDurationSeconds(-1)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                builder.setInvalidatedByBiometricEnrollment(true)
            }

            kpg.init(builder.build())
            kpg.generateKey()
        }
    }

    private fun getSecretKey(alias: String = Constants.DEVICE_WRAP_KEY_ALIAS): SecretKey {
        val k = keyStore.getKey(alias, null) as? SecretKey
        return k ?: throw IllegalArgumentException("Keystore key not found: $alias")
    }

    /* Encrypt a byte[] with the keystore AES key. Returns iv || ciphertext */
    @RequiresApi(Build.VERSION_CODES.P)
    fun keystoreEncrypt(plain: ByteArray, alias: String = Constants.DEVICE_WRAP_KEY_ALIAS): ByteArray {
        ensureDeviceKeyExist(alias)
        val secretKey = getSecretKey(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val ct = cipher.doFinal(plain)
        val iv = cipher.iv
        return iv + ct
    }

    /* Decrypt a blob produced by keystoreEncrypt */
    @RequiresApi(Build.VERSION_CODES.P)
    fun keystoreDecrypt(ivPlusCipher: ByteArray, alias: String = Constants.DEVICE_WRAP_KEY_ALIAS): ByteArray {
        ensureDeviceKeyExist(alias)
        val secretKey = getSecretKey(alias)
        if (ivPlusCipher.size < Constants.GCM_IV_LENGTH + 16) throw IllegalArgumentException("ciphertext too short")
        val iv = ivPlusCipher.copyOfRange(0, Constants.GCM_IV_LENGTH)
        val ct = ivPlusCipher.copyOfRange(Constants.GCM_IV_LENGTH, ivPlusCipher.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(Constants.GCM_TAG_LENGTH, iv)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
        return cipher.doFinal(ct)
    }

    fun biometricCipherForEncrypt(alias: String = Constants.BIOMETRIC_WRAP_KEY_ALIAS): Cipher {
        ensureBiometricKeyExist(alias)
        val secretKey = getSecretKey(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        return cipher
    }

    fun biometricCipherForDecrypt(iv: ByteArray, alias: String = Constants.BIOMETRIC_WRAP_KEY_ALIAS): Cipher {
        ensureBiometricKeyExist(alias)
        val secretKey = getSecretKey(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(Constants.GCM_TAG_LENGTH, iv)
        cipher.init(Cipher.DECRYPT_MODE, secretKey,spec)
        return cipher
    }

    fun deleteAllKeys() {
        val aliases = keyStore.aliases()
        while (aliases.hasMoreElements()) {
            val alias = aliases.nextElement()
            if (alias.startsWith("com.cligga.cliggachat")) {
                try {
                    keyStore.deleteEntry(alias)
                } catch (_: Throwable) {

                }
            }
        }
    }
}