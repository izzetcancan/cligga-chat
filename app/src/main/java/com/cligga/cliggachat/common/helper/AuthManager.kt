package com.cligga.cliggachat.common.helper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.fragment.app.FragmentActivity
import com.cligga.cliggachat.data.crypto.AccountData
import com.cligga.cliggachat.data.repository.AccountRepository
import com.cligga.cliggachat.enums.AccountState
import com.cligga.cliggachat.data.biometric.BiometricGate
import com.cligga.cliggachat.common.constants.Constants
import com.cligga.cliggachat.data.crypto.Crypto
import com.cligga.cliggachat.data.crypto.DevicePbkdf2Kdf
import com.cligga.cliggachat.data.crypto.signature.Ed25519Util
import com.cligga.cliggachat.data.policies.LoginAttemptManager
import com.google.protobuf.ByteString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class AuthManager(
    private val context: Context,
    private val keystoreManager: KeystoreManager = KeystoreManager(context),
    private val repo: AccountRepository = AccountRepository(context),
    private val attemptManager: LoginAttemptManager = LoginAttemptManager(context),
    private var kdf: DevicePbkdf2Kdf = DevicePbkdf2Kdf(iterations = 200_000, keyLength = 32)
) {

    suspend fun hasAccount(): Boolean {
        return repo.hasAccount()
    }

    suspend fun getAccountState(): AccountState = withContext(Dispatchers.Default) {
        if (!repo.hasAccount()) return@withContext AccountState.NO_ACCOUNT

        val backoutInfo = attemptManager.getBackoffInfo(accountExists = true)
        val remainingDelay = backoutInfo.first

        if (remainingDelay > 0) return@withContext AccountState.LOCKED_OUT

        return@withContext AccountState.LOCKED
    }

    suspend fun createAccount(password: CharArray): ByteArray = withContext(Dispatchers.Default) {

        // Generate salt and derive password key (PD)
        val salt = ByteArray(16).also { Constants.secureRandom.nextBytes(it) }
        val pdk = kdf.derive(password, salt, 32)

        // Generate Ed25519 identity keypair
        val (sk64, pk32) = Ed25519Util.generateKeyPair()
        // Generate a random 32-byte master key M
        val masterKey = ByteArray(32).also { Constants.secureRandom.nextBytes(it) }
        // Encrypt the Ed25519 secret key with M
        val encryptedIdentity = Crypto.encryptAesGcm(masterKey, sk64)
        // Encrypt M with PD (PBKDF2-derived key)
        val encPd = Crypto.encryptAesGcm(pdk, masterKey)
        // Wrap Enc_PD with the device keystore key (device binding)
        val wrapped = keystoreManager.keystoreEncrypt(encPd)

        // Store salt, encrypted identity, wrapped master and public key
        val accountData = AccountData.newBuilder()
            .setSalt(ByteString.copyFrom(salt))
            .setEncryptedIdentity(ByteString.copyFrom(encryptedIdentity))
            .setWrappedMasterByDevice(ByteString.copyFrom(wrapped))
            .setPublicKey(ByteString.copyFrom(pk32))
            .setKdfName("pbkdf2")
            .setKdfTimeCost(kdf.iterations)
            .setKdfMemoryKb(0)
            .setKdfParallelism(0)
            .setVersion(2)
            .build()

        repo.saveAccountData(accountData)
        attemptManager.registerSuccessfulAttempt()

        // Wipe sensitive in-memory material
        pdk.fill(0)
        sk64.fill(0)
        masterKey.fill(0)
        password.fill('\u0000')

        // Return public key so caller can advertise identity
        return@withContext pk32
    }

    suspend fun unlockAccount(password: CharArray): ByteArray = withContext(Dispatchers.Default) {
        val backoutInfo = attemptManager.getBackoffInfo(accountExists = hasAccount())
        val remainingDelay = backoutInfo.first
        if (remainingDelay > 0) {
            throw IllegalStateException("Too many attempts. Wait $remainingDelay ms")
        }

        val accountData = repo.loadAccountData()
        if (accountData == AccountData.getDefaultInstance()) {
            throw IllegalStateException("No account present")
        }

        val salt = accountData.salt.toByteArray()
        val encryptedIdentity = accountData.encryptedIdentity.toByteArray()
        val wrapper = accountData.wrappedMasterByDevice.toByteArray()

        if (salt.isEmpty() || encryptedIdentity.isEmpty() || wrapper.isEmpty()) {
            attemptManager.registeredFailedAttempt()
            throw IllegalStateException("Corrupt account data: missing salt or identity or wrapped master")
        }

        // Derive PBKDF2 key (PD) from password and stored salt
        val pdk = kdf.derive(password, salt, 32)

        try {
            // Unwrap Enc_PD with the device keystore key
            val encPd = keystoreManager.keystoreDecrypt(wrapper)
            // Decrypt master key M using PD
            val masterKey = Crypto.decryptAesGcm(pdk, encPd)
            // Decrypt Ed25519 secret key using M
            val sk64 = Crypto.decryptAesGcm(masterKey, encryptedIdentity)
            attemptManager.registerSuccessfulAttempt()
            masterKey.fill(0)
            pdk.fill(0)
            return@withContext sk64
        } catch (e: Exception) {
            attemptManager.registeredFailedAttempt()
            throw IllegalArgumentException("Wrong password or device binding broken", e)
        } finally {
            password.fill('\u0000')
        }
    }

    private fun biometricBlobFile() = context.getFileStreamPath(Constants.BIOMETRIC_WRAPPED_MASTER_FILENAME)

    suspend fun enrollBiometricLogin(activity: FragmentActivity, password: CharArray) {
        val backoutInfo = attemptManager.getBackoffInfo(accountExists = hasAccount())
        val remainingDelay = backoutInfo.first
        if (remainingDelay > 0) {
            throw IllegalStateException("Too many attempts. Wait $remainingDelay ms")
        }

        val accountData = repo.loadAccountData()
        if (accountData == AccountData.getDefaultInstance()) throw IllegalStateException("No account present")

        val salt = accountData.salt.toByteArray()
        val wrapped = accountData.wrappedMasterByDevice.toByteArray()
        if (salt.isEmpty() || wrapped.isEmpty()) throw IllegalStateException("Corrupt account data: missing salt or wrapped master")

        val pdk = kdf.derive(password, salt, 32)

        val masterKey: ByteArray = try {
            val encPd = keystoreManager.keystoreDecrypt(wrapped)
            Crypto.decryptAesGcm(pdk, encPd)
        } catch (e: Exception) {
            attemptManager.registeredFailedAttempt()
            throw IllegalArgumentException("Wrong password or device binding broken", e)
        } finally {
            pdk.fill(0)
            password.fill('\u0000')
        }

        try {
            // Now: require biometric auth to wrap M
            val encryptCipher = keystoreManager.biometricCipherForEncrypt()
            val authCipher = withContext(Dispatchers.Main) {
                BiometricGate.authenticate(
                    activity,
                    encryptCipher,
                    title = "Enable biometric login",
                    subtitle = "Confirm to enable biometric unlock"
                )
            }

            val ct = authCipher.doFinal(masterKey)
            val iv = authCipher.iv
            val blob = iv + ct

            context.openFileOutput(Constants.BIOMETRIC_WRAPPED_MASTER_FILENAME, Context.MODE_PRIVATE).use { it.write(blob) }
        } finally {
            masterKey.fill(0)
        }
    }

    suspend fun unlockWithBiometrics(activity: FragmentActivity): ByteArray = withContext(
        Dispatchers.Default
    ) {
        val f = biometricBlobFile()
        if (!f.exists()) throw IllegalStateException("Biometric login not enabled")

        val blob = context.openFileInput(Constants.BIOMETRIC_WRAPPED_MASTER_FILENAME)
            .use { it.readBytes() }
        if (blob.size < Constants.GCM_IV_LENGTH + 16) throw IllegalStateException("Biometric blob corrupted")

        val iv = blob.copyOfRange(0, Constants.GCM_IV_LENGTH)
        val ct = blob.copyOfRange(Constants.GCM_IV_LENGTH, blob.size)

        val decryptCipher = keystoreManager.biometricCipherForDecrypt(iv)
        val authedCipher = withContext(Dispatchers.Main) {
            BiometricGate.authenticate(
                activity,
                decryptCipher,
                title = "Unlock",
                subtitle = "Authenticate to unlock"
            )
        }

        val masterKey = authedCipher.doFinal(ct)

        try {
            val accountData = repo.loadAccountData()
            if (accountData == AccountData.getDefaultInstance()) throw IllegalStateException("No account present")
            val encryptedIdentity = accountData.encryptedIdentity.toByteArray()
            if (encryptedIdentity.isEmpty()) throw IllegalStateException("Corrupt account data: missing identity")

            val sk64 = Crypto.decryptAesGcm(masterKey, encryptedIdentity)
            attemptManager.registerSuccessfulAttempt()
            return@withContext sk64
        } catch (e: Exception) {
            // Not a password attempt
            throw IllegalStateException("Biometric unlock failed", e)
        } finally {
            blob.fill(0)
            masterKey.fill(0)
        }
    }

    suspend fun disableBiometricLogin() = withContext(Dispatchers.Default) {
        val f = biometricBlobFile()
        if (f.exists()) {
            context.deleteFile(Constants.BIOMETRIC_WRAPPED_MASTER_FILENAME)
        }
    }

    private fun recoveryBlobFile() =
        File(context.noBackupFilesDir, Constants.RECOVERY_BLOB_FILENAME)

    private fun encodeRecovery(byte: ByteArray): String {
        return Base64.encodeToString(byte, Base64.NO_WRAP)
    }

    private fun decodeRecovery(code: CharArray): ByteArray {
        val s = String(code).trim()
        return Base64.decode(s, Base64.DEFAULT)
    }

    private suspend fun deriveRecoveryKey(code: CharArray, salt: ByteArray, outLen: Int = 32): ByteArray =
        withContext(Dispatchers.Default) {
            try {
                val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                val spec = PBEKeySpec(code, salt, Constants.RECOVERY_PBKDF2_ITERATIONS, outLen * 8)
                factory.generateSecret(spec).encoded
            } finally {
                code.fill('\u0000')
            }
        }

    suspend fun rotateRecoveryCode(password: CharArray): String {
        // Rotation is logically identical to generation.
        return generateRecoveryCode(password)
    }

    fun isRecoveryEnrolled(): Boolean = recoveryBlobFile().exists()

    suspend fun generateRecoveryCode(password: CharArray): String =
        withContext(Dispatchers.Default) {
            //Get M by doing the password unwrap steps
            val backOutInfo = attemptManager.getBackoffInfo(accountExists = hasAccount())
            val remainingDelay = backOutInfo.first
            if (remainingDelay > 0) throw IllegalStateException("Too many attempts. Wait ${remainingDelay} ms")

            val accountData = repo.loadAccountData()
            if (accountData == AccountData.getDefaultInstance()) throw IllegalStateException("No account present")

            val saltPwd = accountData.salt.toByteArray()
            val wrapped = accountData.wrappedMasterByDevice.toByteArray()
            if (saltPwd.isEmpty() || wrapped.isEmpty()) throw IllegalStateException("Corrupt account data: missing salt or wrapped master")

            val pdk = kdf.derive(password, saltPwd, 32)

            val masterKey: ByteArray = try {
                val encPd = keystoreManager.keystoreDecrypt(wrapped)
                Crypto.decryptAesGcm(pdk, encPd)
            } catch (e: Exception) {
                attemptManager.registeredFailedAttempt()
                throw IllegalArgumentException("Wrong password or device binding broken", e)
            } finally {
                pdk.fill(0)
                password.fill('\u0000')
            }

            try {
                // Generate high-entropy recovery code bytes
                val codeBytes = ByteArray(Constants.RECOVERY_CODE_BYTES).also {
                    Constants.secureRandom.nextBytes(it)
                }
                val codeString = encodeRecovery(codeBytes)

                // Derive key from the recovery code
                val saltRec = ByteArray(16).also { Constants.secureRandom.nextBytes(it) }
                val recKey = deriveRecoveryKey(codeString.toCharArray(), saltRec, 32)

                // Encrypt master key M with recovery-derived key
                val encM = Crypto.encryptAesGcm(recKey, masterKey)
                recKey.fill(0)

                // Persist recovery blob = version(1) || saltRec(32) || encM(iv||ct)
                val version = byteArrayOf(1)
                val blob = version + saltRec + encM
                withContext(Dispatchers.IO) {
                    recoveryBlobFile().outputStream().use { it.write(blob) }
                }

                return@withContext codeString
            } finally {
                masterKey.fill(0)
            }
        }

    suspend fun resetPasswordWithRecoveryCode(recoveryCode: CharArray, newPassword: CharArray) =
        withContext(
            Dispatchers.Default
        ) {
            val f = recoveryBlobFile()
            if (!f.exists()) throw IllegalStateException("Recovery not enrolled")

            val blob = withContext(Dispatchers.IO) {
                recoveryBlobFile().inputStream().use { it.readBytes() }
            }
            if (blob.size < 1 + 16 + Constants.GCM_IV_LENGTH + 16) throw IllegalStateException("Recovery blob corrupted")

            val version = blob[0]
            if (version.toInt() != 1) throw IllegalStateException("Unspported recovery version")

            val saltRec = blob.copyOfRange(1, 1 + 16)
            val encM = blob.copyOfRange(1 + 16, blob.size)

            // Derive recovery key and decrypt M
            val recKey = deriveRecoveryKey(recoveryCode, saltRec, 32)
            val masterKey: ByteArray = try {
                Crypto.decryptAesGcm(recKey, encM)
            } catch (e: Exception) {
                throw IllegalArgumentException("Invalid recovery code", e)
            } finally {
                recKey.fill(0)
                recoveryCode.fill('\u0000')
            }

            try {
                // Create new password-derived key and re-wrap M
                val newSaltPwd = ByteArray(16).also { Constants.secureRandom.nextBytes(it) }
                val newPdk = kdf.derive(newPassword, newSaltPwd, 32)

                val newEncPd = Crypto.encryptAesGcm(newPdk, masterKey)
                val newWrapped = keystoreManager.keystoreEncrypt(newEncPd)

                // Update AccountData
                val cur = repo.loadAccountData()
                if (cur == AccountData.getDefaultInstance()) throw IllegalStateException("No account present")

                val updated = cur.toBuilder()
                    .setSalt(ByteString.copyFrom(newSaltPwd))
                    .setWrappedMasterByDevice(ByteString.copyFrom(newWrapped))
                    .setKdfName("pbkdf2")
                    .setKdfTimeCost(kdf.iterations)
                    .setKdfMemoryKb(0)
                    .setKdfParallelism(0)
                    .setVersion(3)
                    .build()

                repo.saveAccountData(updated)
                attemptManager.registerSuccessfulAttempt()

                // Wipe
                newPdk.fill(0)
                newPassword.fill('\u0000')
                newEncPd.fill(0)
                blob.fill(0)
            } finally {
                masterKey.fill(0)
            }

        }

    // Intent to let user choose where to save the migration file
    fun buildSafCreateMigrationIntent(): Intent {
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
        }
    }

    // Intent to let user pick an existing migration file
    fun buildSafOpenMigrationIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
        }
    }

    // Write migration package to a SAF Uri (export)
    suspend fun exportingMigrationToSafUi(
        passwordOrRecovery: CharArray,
        useRecovery: Boolean,
        migrationPassword: CharArray,
        uri: Uri
    ) = withContext(Dispatchers.IO) {
        val bytes = exportMigrationPackage(passwordOrRecovery, useRecovery, migrationPassword)
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: throw IllegalStateException("Cannot open SAF uri for writing")
    }

    // Read migration package from a SAF Uri (import)
    suspend fun importMigrationFromSafUri(
        uri: Uri,
        migrationPassword: CharArray,
        newPassword: CharArray
    ): ByteArray = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Cannot open SAF uri for reading")
        return@withContext importMigrationPackage(bytes, migrationPassword, newPassword)
    }

    fun migrationPackageFingerprint(pkgBytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val hash = md.digest(pkgBytes)

        // Take first 8 bytes (64 bits) for display
        return hash
            .take(8)
            .chunked(2)
            .joinToString("-") { chunk ->
                chunk.joinToString("") { "%02X".format(it) }
            }
    }

    // For later usage (like QR, bluetooth transfer or nearby share)
    suspend fun exportMigrationToFile(
        passwordOrRecovery: CharArray,
        useRecovery: Boolean,
        migrationPassword: CharArray,
        outFile: File
    ) = withContext(Dispatchers.IO) {
        val bytes = exportMigrationPackage(passwordOrRecovery, useRecovery, migrationPassword)
        outFile.outputStream().use { it.write(bytes) }
    }

    // For later usage (like QR, bluetooth transfer or nearby share)
    suspend fun importMigrationFromFile(inFile: File, migrationPassword: CharArray, newPassword: CharArray): ByteArray =
        withContext(
            Dispatchers.IO
        ) {
            val bytes = inFile.inputStream().use { it.readBytes() }
            return@withContext importMigrationPackage(bytes, migrationPassword, newPassword)
        }

    private data class MigrationPackage(
        val version: Int,
        val publicKey: ByteArray,
        val encryptedIdentity: ByteArray,
        val saltPwd: ByteArray,
        val kdfIterations: Int,
        val saltMigration: ByteArray,
        val encMasterForMigration: ByteArray
    )

    private fun ByteArrayOutputStream_writeBytesWithLen(out: DataOutputStream, b: ByteArray) {
        out.writeInt(b.size)
        out.write(b)
    }

    private fun ByteArrayInputStream_readBytesWithLen(inp: DataInputStream): ByteArray {
        val n = inp.readInt()
        require(n >= 0 && n <= 10_000_000) { "Invalid length in migration package" }
        val b = ByteArray(n)
        inp.readFully(b)
        return b
    }

    private fun serializeMigrationPackage(p: MigrationPackage): ByteArray {
        val bos = ByteArrayOutputStream()
        val out = DataOutputStream(bos)
        out.writeInt(p.version)
        ByteArrayOutputStream_writeBytesWithLen(out, p.publicKey)
        ByteArrayOutputStream_writeBytesWithLen(out, p.encryptedIdentity)
        ByteArrayOutputStream_writeBytesWithLen(out, p.saltPwd)
        out.writeInt(p.kdfIterations)
        ByteArrayOutputStream_writeBytesWithLen(out, p.saltMigration)
        ByteArrayOutputStream_writeBytesWithLen(out, p.encMasterForMigration)
        out.flush()
        return bos.toByteArray()
    }

    private fun deserializeMigrationPackage(bytes: ByteArray): MigrationPackage {
        val inp = DataInputStream(ByteArrayInputStream(bytes))
        val version = inp.readInt()
        require(version == 1) { "Unsupported migration package version: ${version}" }
        val publicKey = ByteArrayInputStream_readBytesWithLen(inp)
        val encryptedIdentity = ByteArrayInputStream_readBytesWithLen(inp)
        val saltPwd = ByteArrayInputStream_readBytesWithLen(inp)
        val iter = inp.readInt()
        val saltMigration = ByteArrayInputStream_readBytesWithLen(inp)
        val encM = ByteArrayInputStream_readBytesWithLen(inp)
        return MigrationPackage(
            version = version,
            publicKey = publicKey,
            encryptedIdentity = encryptedIdentity,
            saltPwd = saltPwd,
            kdfIterations = iter,
            saltMigration = saltMigration,
            encMasterForMigration = encM
        )
    }

    private suspend fun unwrapMasterWithPassword(password: CharArray, accountData: AccountData): ByteArray {
        val saltPwd = accountData.salt.toByteArray()
        val wrapped = accountData.wrappedMasterByDevice.toByteArray()
        require(saltPwd.isNotEmpty() && wrapped.isNotEmpty()) { "Corrupt account data: missing salt or wrapped master" }
        val pdk = kdf.derive(password, saltPwd, 32)
        try {
            val encPd = keystoreManager.keystoreDecrypt(wrapped)
            return Crypto.decryptAesGcm(pdk, encPd)
        } finally {
            pdk.fill(0)
            password.fill('\u0000')
        }
    }

    private suspend fun unwrapMasterWithRecovery(recoveryCode: CharArray): ByteArray {
        val f = recoveryBlobFile()
        if (!f.exists())  throw IllegalStateException("Recovery not enrolled")

        val blob = withContext(Dispatchers.IO) { f.inputStream().use { it.readBytes() } }
        if (blob.size < 1 + 16 + Constants.GCM_IV_LENGTH + 16) throw IllegalStateException("Recovery blob corrupted")
        val version = blob[0]
        if (version.toInt() != 1) throw IllegalStateException("unsupported recovery version")
        val saltRec = blob.copyOfRange(1, 1 + 16)
        val encM = blob.copyOfRange(1 + 16, blob.size)

        val recKey = deriveRecoveryKey(recoveryCode, saltRec, 32)
        try {
            return Crypto.decryptAesGcm(recKey, encM)
        } finally {
            blob.fill(0)
            recKey.fill(0)
            recoveryCode.fill('\u0000')
        }
    }

    suspend fun exportMigrationPackage(
        passwordOrRecovery: CharArray,
        useRecovery: Boolean,
        migrationPassword: CharArray
    ): ByteArray = withContext(Dispatchers.Default) {
        val accountData = repo.loadAccountData()
        if (accountData == AccountData.getDefaultInstance()) throw IllegalStateException("No account present")

        val masterKey = if (useRecovery) {
            unwrapMasterWithRecovery(passwordOrRecovery)
        } else {
            unwrapMasterWithPassword(passwordOrRecovery, accountData)
        }

        try {
            val saltMig = ByteArray(16).also { Constants.secureRandom.nextBytes(it) }
            val migKey = kdf.derive(migrationPassword, saltMig, 32)

            val encM = Crypto.encryptAesGcm(migKey, masterKey)

            val pkg = MigrationPackage(
                version = 1,
                publicKey = accountData.publicKey.toByteArray(),
                encryptedIdentity = accountData.encryptedIdentity.toByteArray(),
                saltPwd = accountData.salt.toByteArray(),
                kdfIterations = accountData.kdfTimeCost.toInt().takeIf { it > 0 } ?: kdf.iterations,
                saltMigration = saltMig,
                encMasterForMigration = encM
            )

            migKey.fill(0)
            migrationPassword.fill('\u0000')

            return@withContext serializeMigrationPackage(pkg)
        } finally {
            masterKey.fill(0)
        }
    }

    suspend fun importMigrationPackage(
        pkgBytes: ByteArray,
        migrationPassword: CharArray,
        newPassword: CharArray
    ): ByteArray = withContext(Dispatchers.Default) {
        val pkg = deserializeMigrationPackage(pkgBytes)

        val migKey = kdf.derive(migrationPassword, pkg.saltMigration, 32)
        val masterKey = try {
            Crypto.decryptAesGcm(migKey, pkg.encMasterForMigration)
        } finally {
            migKey.fill(0)
            migrationPassword.fill('\u0000')
        }

        try {
            // New password derived key
            val newSaltPwd = ByteArray(16).also { Constants.secureRandom.nextBytes(it) }
            val newKdfIterations = pkg.kdfIterations.takeIf { it > 0 } ?: kdf.iterations
            val newPdk = DevicePbkdf2Kdf(iterations = newKdfIterations, keyLength = 32).derive(
                newPassword,
                newSaltPwd,
                32
            )

            val encPd = Crypto.encryptAesGcm(newPdk, masterKey)
            val wrapped = keystoreManager.keystoreEncrypt(encPd)

            val accountData = AccountData.newBuilder()
                .setPublicKey(ByteString.copyFrom(pkg.publicKey))
                .setEncryptedIdentity(ByteString.copyFrom(pkg.encryptedIdentity))
                .setWrappedMasterByDevice(ByteString.copyFrom(wrapped))
                .setSalt(ByteString.copyFrom(newSaltPwd))
                .setKdfTimeCost(newKdfIterations)
                .setKdfMemoryKb(0)
                .setKdfParallelism(0)
                .setVersion(10) //Look
                .build()

            repo.saveAccountData(accountData)
            attemptManager.registerSuccessfulAttempt()

            newPdk.fill(0)
            newPassword.fill('\u0000')
            encPd.fill(0)

            return@withContext pkg.publicKey
        } finally {
            masterKey.fill(0)
        }
    }

    private fun wipeFile(f: File) {
        if (!f.exists()) return
        try {
            f.outputStream().use { out ->
                val zeros = ByteArray(4096)
                var remaining = f.length()
                while (remaining > 0) {
                    val n = minOf(remaining, zeros.size.toLong()).toInt()
                    out.write(zeros, 0, n)
                    remaining -= n
                }
                out.flush()
            }
        } catch (_: Throwable) {

        }
        f.delete()
    }

    suspend fun deleteAccount() = withContext(Dispatchers.IO) {
        repo.deleteAccount()

        wipeFile(recoveryBlobFile())

        wipeFile(biometricBlobFile())

        try {
            keystoreManager.deleteAllKeys()
        } catch (_: Throwable) {

        }

        attemptManager.reset()
    }

    suspend fun signMessageWithPassword(password: CharArray, message: ByteArray): ByteArray =
        withContext(
            Dispatchers.Default
        ) {
            val sk = unlockAccount(password)
            try {
                return@withContext Ed25519Util.sign(sk, message)
            } finally {
                sk.fill(0)
            }
        }

    suspend fun verifyMessage(message: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean =
        withContext(
            Dispatchers.Default
        ) {
            return@withContext Ed25519Util.verify(publicKey, message, signature)
        }
}