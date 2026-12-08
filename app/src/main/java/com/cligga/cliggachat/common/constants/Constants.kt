package com.cligga.cliggachat.common.constants

import java.security.SecureRandom

object Constants {
    const val KEYSTORE_PROVIDER = "AndroidKeyStore"

    const val ATTEMPT_HMAC_KEY_ALIAS = "com.cligga.cliggachat.ATTEMPT_HMAC_KEY"

    const val DEVICE_WRAP_KEY_ALIAS = "com.cligga.cliggachat.keystore.device.wrap.v1"

    const val BIOMETRIC_WRAP_KEY_ALIAS = "com.cligga.cliggachat.BIOMETRIC_WRAP_KEY"

    const val BIOMETRIC_WRAPPED_MASTER_FILENAME = "biometric_wrapped_master.bin"

    const val RECOVERY_BLOB_FILENAME = "recovery_master.blob"

    const val RECOVERY_CODE_BYTES = 16

    const val RECOVERY_PBKDF2_ITERATIONS = 250_000

    const val AES_KEY_SIZE = 256
    const val GCM_TAG_LENGTH = 128
    const val GCM_IV_LENGTH = 12
    val secureRandom = SecureRandom()

    // Backoff policy defaults
    const val BACKOFF_BASE_MS = 1000L // 1 second base
    const val BACKOFF_MAX_MS = 60_000L // cap per attempt
    const val MAX_ATTEMPT_BEFORE_LOCKOUT = 3 // Gurupla konuş ona göre belirle
    const val LOCKOUT_DURATION_MS = 15 * 60_000L // 15 minutes full lockout after many attempts
}