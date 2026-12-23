package com.nuvio.app.features.profiles

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.lang.ref.WeakReference
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal actual val fingerprintVault: FingerprintVault get() = AndroidFingerprintVault

/**
 * Keeps each PIN encrypted with its own Keystore key. The key works only straight after a fingerprint
 * the phone trusts, once per fingerprint, and Android destroys it when another fingerprint is added.
 */
internal object AndroidFingerprintVault : FingerprintVault {
    internal const val PREFERENCES_NAME = "nuvio_profile_fingerprint"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    private var appContext: Context? = null
    private var preferences: SharedPreferences? = null
    private var activity = WeakReference<FragmentActivity>(null)

    fun initialize(context: Context) {
        appContext = context.applicationContext
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    /** The prompt shows on the activity that was in front last. */
    fun bindActivity(activity: FragmentActivity) {
        this.activity = WeakReference(activity)
    }

    override fun support(): FingerprintSupport {
        val context = appContext ?: return FingerprintSupport.Unavailable
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) {
            return FingerprintSupport.Unavailable
        }
        return when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> FingerprintSupport.Ready
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> FingerprintSupport.NoneSaved
            else -> FingerprintSupport.Unavailable
        }
    }

    override fun load(profileIndex: Int): String? = preferences?.getString(entry(profileIndex), null)

    override fun save(profileIndex: Int, payload: String) {
        preferences?.edit()?.putString(entry(profileIndex), payload)?.commit()
    }

    override fun remove(profileIndex: Int) {
        preferences?.edit()?.remove(entry(profileIndex))?.commit()
        runCatching { keyStore().deleteEntry(alias(profileIndex)) }
    }

    override suspend fun seal(
        profileIndex: Int,
        value: String,
        prompt: FingerprintPrompt,
    ): FingerprintResult = guarded {
        val cipher = withContext(Dispatchers.Default) {
            Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, createKey(profileIndex)) }
        }
        authenticate(cipher, prompt, ifUnusable = FingerprintResult.Failed()) { unlocked ->
            val sealed = unlocked.doFinal(value.encodeToByteArray())
            "${unlocked.iv.toBase64()}:${sealed.toBase64()}"
        }
    }

    override suspend fun open(
        profileIndex: Int,
        sealed: String,
        prompt: FingerprintPrompt,
    ): FingerprintResult = guarded {
        val (iv, data) = sealed.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = withContext(Dispatchers.Default) {
            val key = keyStore().getKey(alias(profileIndex), null) as? SecretKey
            key?.let {
                Cipher.getInstance(TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, it, GCMParameterSpec(TAG_BITS, iv))
                }
            }
        } ?: return@guarded FingerprintResult.KeyLost
        authenticate(cipher, prompt, ifUnusable = FingerprintResult.KeyLost) { unlocked ->
            unlocked.doFinal(data).decodeToString()
        }
    }

    private inline fun guarded(block: () -> FingerprintResult): FingerprintResult =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: KeyPermanentlyInvalidatedException) {
            FingerprintResult.KeyLost
        } catch (_: UnrecoverableKeyException) {
            FingerprintResult.KeyLost
        } catch (_: Exception) {
            FingerprintResult.Failed()
        }

    /** Runs [use] with the cipher the fingerprint unlocked. Without that cipher there is no result. */
    private suspend fun authenticate(
        cipher: Cipher,
        prompt: FingerprintPrompt,
        ifUnusable: FingerprintResult,
        use: (Cipher) -> String,
    ): FingerprintResult = withContext<FingerprintResult>(Dispatchers.Main.immediate) {
        val host = activity.get()
        if (host == null || host.isFinishing || host.supportFragmentManager.isStateSaved) {
            return@withContext FingerprintResult.Failed()
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(prompt.title)
            .setNegativeButtonText(prompt.cancel)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .build()
        suspendCancellableCoroutine<FingerprintResult> { continuation ->
            fun finish(result: FingerprintResult) {
                if (continuation.isActive) continuation.resume(result)
            }
            val executor = ContextCompat.getMainExecutor(host)
            val biometricPrompt = BiometricPrompt(
                host,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val unlocked = result.cryptoObject?.cipher
                        finish(
                            runCatching<FingerprintResult> { FingerprintResult.Done(use(requireNotNull(unlocked))) }
                                .getOrElse { ifUnusable },
                        )
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        finish(
                            when (errorCode) {
                                BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                                BiometricPrompt.ERROR_USER_CANCELED,
                                BiometricPrompt.ERROR_CANCELED,
                                BiometricPrompt.ERROR_TIMEOUT,
                                -> FingerprintResult.Dismissed
                                else -> FingerprintResult.Failed(errString.toString())
                            },
                        )
                    }
                },
            )
            continuation.invokeOnCancellation {
                executor.execute { biometricPrompt.cancelAuthentication() }
            }
            biometricPrompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        }
    }

    private fun createKey(profileIndex: Int): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias(profileIndex),
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun entry(profileIndex: Int) = "sealed_pin_$profileIndex"

    private fun alias(profileIndex: Int) = "anivio_profile_fingerprint_$profileIndex"

    private fun ByteArray.toBase64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
}
