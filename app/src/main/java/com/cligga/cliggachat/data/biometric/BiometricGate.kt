package com.cligga.cliggachat.data.biometric

import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.lang.IllegalStateException
import javax.crypto.Cipher
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

object BiometricGate {
    suspend fun authenticate(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String = "Unlock",
        subtitle: String = "Use biometrics or device credential"
    ): Cipher = suspendCoroutine { cont ->
        val executor = ContextCompat.getMainExecutor(activity)

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                val c = result.cryptoObject?.cipher
                if (c != null) {
                    cont.resume(c)
                } else {
                    cont.resumeWithException(IllegalStateException("Missing cipher"))
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                cont.resumeWithException(IllegalStateException(errString.toString()))
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                // User used wrong biometric
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)

        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            infoBuilder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            infoBuilder.setDeviceCredentialAllowed(true)
        }

        val info = infoBuilder.build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}