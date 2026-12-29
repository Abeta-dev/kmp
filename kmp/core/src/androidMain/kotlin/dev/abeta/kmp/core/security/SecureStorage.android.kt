@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.abeta.kmp.core.platform.AbetaAndroidContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64

private const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val AES_GCM_TRANSFORM = "AES/GCM/NoPadding"
private const val AES_KEY_SIZE_BITS = 256
private const val GCM_TAG_BITS = 128

private class AndroidKeyStoreSecureStore(
    context: Context,
    serviceName: String,
) : SecureKeyValueStore {
    private val lock = Any()
    private val sanitizedService = sanitizeAndroidSecureServiceName(serviceName)
    private val alias = "abeta_kmp_aes_gcm_$sanitizedService"
    private val prefs =
        context.applicationContext.getSharedPreferences(
            "dev.abeta.kmp.secure.$sanitizedService",
            Context.MODE_PRIVATE,
        )

    override val storageBackend: String = "AndroidKeyStoreAesGcm"
    override val isHardwareOrOsEncrypted: Boolean = true

    override fun getString(key: String): String? =
        synchronized(lock) {
            val blob = prefs.getString(key, null) ?: return null
            decryptOrNull(blob)
        }

    override fun putString(
        key: String,
        value: String,
    ) {
        synchronized(lock) {
            val sealed =
                runCatching { encrypt(value) }
                    .recoverCatching {
                        resetInvalidatedKey()
                        encrypt(value)
                    }.getOrNull() ?: return
            prefs.edit().putString(key, sealed).apply()
        }
    }

    override fun remove(key: String) {
        synchronized(lock) {
            prefs.edit().remove(key).apply()
        }
    }

    override fun clear() {
        synchronized(lock) {
            prefs.edit().clear().apply()
        }
    }

    override fun contains(key: String): Boolean = synchronized(lock) { prefs.contains(key) }

    override fun keys(): Set<String> = synchronized(lock) { prefs.all.keys.toSet() }

    private fun resetInvalidatedKey() {
        synchronized(lock) {
            runCatching {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
                if (keyStore.containsAlias(alias)) {
                    keyStore.deleteEntry(alias)
                }
            }
            prefs.edit().clear().apply()
        }
    }

    private fun secretKey(): SecretKey =
        synchronized(lock) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE_PROVIDER)
            generator.init(
                KeyGenParameterSpec
                    .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(AES_KEY_SIZE_BITS)
                    .build(),
            )
            generator.generateKey()
        }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val sealed = cipher.doFinal(plaintext.encodeToByteArray())
        val ivEncoded = Base64.encode(cipher.iv)
        val ciphertextEncoded = Base64.encode(sealed)
        return "$ivEncoded:$ciphertextEncoded"
    }

    private fun decryptOrNull(payload: String): String? =
        runCatching {
            val parts = payload.split(':', limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0])
            val ciphertext = Base64.decode(parts[1])
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext).decodeToString()
        }.getOrNull()
}

private val SERVICE_NAME_INVALID_CHARS = Regex("[^A-Za-z0-9._-]")

internal fun sanitizeAndroidSecureServiceName(raw: String): String {
    val cleaned = raw.replace(SERVICE_NAME_INVALID_CHARS, "_")
    return cleaned.ifBlank { "default" }
}

/**
 * Creates an Android [SecureKeyValueStore] backed by Android KeyStore AES-256-GCM and
 * `SharedPreferences`.
 *
 * On a real Android runtime this requires [AbetaAndroidContext.initialize] to have run (typically in
 * `Application.onCreate()`); otherwise it throws [IllegalStateException] instead of silently degrading
 * to a software-key file store whose key would sit beside the data. Only plain-JVM Android host unit
 * tests (no Android runtime, no `Context`) get the restricted AES-256-GCM file-backed test fallback.
 *
 * @throws IllegalStateException on an Android device or emulator when [AbetaAndroidContext] is not initialized.
 */
actual fun createSecureKeyValueStore(serviceName: String): SecureKeyValueStore =
    createSecureKeyValueStore(serviceName = serviceName, androidRuntime = isAndroidRuntime())

internal fun createSecureKeyValueStore(
    serviceName: String,
    androidRuntime: Boolean,
): SecureKeyValueStore {
    val context = AbetaAndroidContext.applicationContextOrNull()
    if (context != null) {
        return AndroidKeyStoreSecureStore(context = context, serviceName = serviceName)
    }
    check(!androidRuntime) {
        "createSecureKeyValueStore(\"$serviceName\") was called before AbetaAndroidContext.initialize(context). " +
            "Call AbetaAndroidContext.initialize(applicationContext) in Application.onCreate() so secrets are " +
            "sealed by the Android KeyStore; Abeta KMP no longer falls back to a software-key file store on devices."
    }
    return AndroidFileFallbackSecureStore(serviceName = serviceName)
}

/**
 * `true` on ART/Dalvik (devices and emulators, which report `java.vm.name = "Dalvik"`); `false` on a
 * plain JVM such as Android host unit tests, where `android.*` classes are stubs and no KeyStore exists.
 */
internal fun isAndroidRuntime(
    vmName: String? = System.getProperty("java.vm.name"),
    vendor: String? = System.getProperty("java.vendor"),
): Boolean =
    vmName.orEmpty().contains("Dalvik", ignoreCase = true) ||
        vendor.orEmpty().contains("Android", ignoreCase = true)
