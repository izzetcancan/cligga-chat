package com.cligga.cliggachat.data.policies

import android.content.Context
import android.util.Base64
import com.cligga.cliggachat.common.constants.Constants
import com.cligga.cliggachat.common.helper.KeystoreManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.math.min
import kotlin.math.pow

class LoginAttemptManager(private val context: Context, private val keystoreManager: KeystoreManager = KeystoreManager(
    context
)
) {
    private val filename = "attempts.json"

    data class AttemptInfo(val attempts: Int, val lastAttemptMs: Long, val lockedUntilMs: Long)

    private fun stateFile() = context.getFileStreamPath(filename)
    fun stateFileExists(): Boolean = stateFile().exists()

    private suspend fun read(accountExists: Boolean): AttemptInfo = withContext(Dispatchers.IO) {
        if (!accountExists) {
            throw IllegalStateException("Account doesn't exist")
        }
        val f = stateFile()
        val now = System.currentTimeMillis()

        if (!f.exists()) {
            return@withContext AttemptInfo(
                Constants.MAX_ATTEMPT_BEFORE_LOCKOUT,
                now,
                now + Constants.BACKOFF_MAX_MS
            )
        } else {
            AttemptInfo(0, 0L, 0L)
        }
        val s = context.openFileInput(filename).bufferedReader().use { it.readText() }
        val parts = s.split(',')
        if (parts.size != 4) {
            return@withContext AttemptInfo(
                Constants.MAX_ATTEMPT_BEFORE_LOCKOUT,
                now,
                now + Constants.BACKOFF_MAX_MS
            )
        }
        val attempts = parts[0].toIntOrNull()
        val last = parts[1].toLongOrNull()
        val locked = parts[2].toLongOrNull()
        val macB64 = parts[3]
        if (attempts == null || last == null || locked == null) {
            return@withContext AttemptInfo(
                Constants.MAX_ATTEMPT_BEFORE_LOCKOUT,
                now,
                now + Constants.BACKOFF_MAX_MS
            )
        }

        val dataStr = "${attempts},${last},${locked}"
        val expected = try {
            keystoreManager.hmacSha256(dataStr.toByteArray(Charsets.UTF_8))
        } catch (_: Throwable) {
            return@withContext AttemptInfo(
                Constants.MAX_ATTEMPT_BEFORE_LOCKOUT,
                now,
                now + Constants.BACKOFF_MAX_MS
            )
        }

        val got = try {
            Base64.decode(macB64, Base64.DEFAULT)
        } catch (_: Throwable) {
            expected.fill(0)
            return@withContext AttemptInfo(
                Constants.MAX_ATTEMPT_BEFORE_LOCKOUT,
                now,
                now + Constants.BACKOFF_MAX_MS
            )
        }

        val ok = MessageDigest.isEqual(expected, got)
        expected.fill(0)
        got.fill(0)

        if (!ok) {
            return@withContext AttemptInfo(
                Constants.MAX_ATTEMPT_BEFORE_LOCKOUT,
                now,
                now + Constants.BACKOFF_MAX_MS
            )
        }

        return@withContext AttemptInfo(attempts, last, locked)
    }

    private suspend fun write(info: AttemptInfo) = withContext(Dispatchers.IO) {
        val dataStr = "${info.attempts},${info.lastAttemptMs},${info.lockedUntilMs}"
        val mac = keystoreManager.hmacSha256(dataStr.toByteArray(Charsets.UTF_8))
        val macB64 = Base64.encodeToString(mac, Base64.NO_WRAP)
        mac.fill(0)
        val s = "$dataStr, $macB64"
        context.openFileOutput(filename, Context.MODE_PRIVATE)
            .use { it.write(s.toByteArray(Charsets.UTF_8)) }
    }

    suspend fun registeredFailedAttempt(): AttemptInfo = withContext(Dispatchers.Default) {
        val cur = read(accountExists = true)
        val attempts = cur.attempts + 1
        val now = System.currentTimeMillis()

        var lockedUntil = cur.lockedUntilMs
        if (attempts >= Constants.MAX_ATTEMPT_BEFORE_LOCKOUT) {
            lockedUntil = now + Constants.LOCKOUT_DURATION_MS
        }

        val info = AttemptInfo(attempts, now, lockedUntil)
        write(info)
        return@withContext info
    }

    suspend fun registerSuccessfulAttempt() = withContext(Dispatchers.Default) {
        write(AttemptInfo(0, System.currentTimeMillis(), 0L))
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        val f = context.getFileStreamPath(filename)
        if (f.exists()) {
            f.delete()
        }
    }

    suspend fun getBackoffInfo(accountExists: Boolean): Pair<Long, Int> =
        withContext(Dispatchers.Default) {
            val cur = read(accountExists = accountExists)
            val now = System.currentTimeMillis()

            // Hard lockout still active
            if (cur.lockedUntilMs > now) {
                val remaining = cur.lockedUntilMs - now
                return@withContext Pair(remaining, cur.attempts)
            }

            val attempts = cur.attempts
            if (attempts == 0) return@withContext Pair(0L, 0)

            // Soft backoff starts only after 2 failed attempts
            if (attempts < 2) {
                return@withContext Pair(0L, attempts)
            }

            // Calculate remaining soft backoff time
            val backoff = calculatedBackoff(attempts)
            val elapsed = now - cur.lastAttemptMs
            val remaining = (backoff - elapsed).coerceAtLeast(0L)

            return@withContext Pair(remaining, attempts)
        }

    private fun calculatedBackoff(attempts: Int): Long {
        // exponential backoff: base * 2^(attempts-1), capped
        val base = Constants.BACKOFF_BASE_MS
        val raw = base * 2.0.pow((attempts - 1).coerceAtLeast(0)).toLong()
        return min(raw, Constants.BACKOFF_MAX_MS)
    }
}