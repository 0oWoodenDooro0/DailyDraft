package com.dailydraft.app.data.repository

import android.content.SharedPreferences
import android.util.Base64
import com.dailydraft.app.data.security.AesGcmCipher
import com.dailydraft.app.data.security.EncryptedPayload
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.GeneralSecurityException

class EncryptedApiKeyStore(
    private val preferences: SharedPreferences,
    private val cipher: AesGcmCipher,
    private val degradedEventLogger: DegradedEventLogger,
) : ApiKeyStore {
    private val hasKeyFlow = MutableStateFlow(hasStoredPayload())

    override fun observeHasApiKey(): Flow<Boolean> = hasKeyFlow.asStateFlow()

    override fun hasApiKey(): Boolean = hasStoredPayload()

    override fun getApiKey(): String? {
        val ciphertextEncoded = preferences.getString(KEY_CIPHERTEXT, null) ?: return null
        val ivEncoded = preferences.getString(KEY_IV, null) ?: return null
        return try {
            val payload =
                EncryptedPayload(
                    ciphertext = Base64.decode(ciphertextEncoded, Base64.NO_WRAP),
                    iv = Base64.decode(ivEncoded, Base64.NO_WRAP),
                )
            val decrypted = cipher.decrypt(payload)
            String(decrypted, Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        } catch (e: GeneralSecurityException) {
            resetCorruptedState(e, fallbackCause = "GeneralSecurityException")
            null
        } catch (e: IllegalArgumentException) {
            resetCorruptedState(e, fallbackCause = "IllegalArgumentException")
            null
        }
    }

    override fun saveApiKey(rawKey: String): Result<Unit> {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("API key cannot be blank."))
        }
        return try {
            val encrypted = cipher.encrypt(trimmed.toByteArray(Charsets.UTF_8))
            val encodedCiphertext = Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP)
            val encodedIv = Base64.encodeToString(encrypted.iv, Base64.NO_WRAP)
            val saved =
                preferences
                    .edit()
                    .putString(KEY_CIPHERTEXT, encodedCiphertext)
                    .putString(KEY_IV, encodedIv)
                    .commit()
            if (!saved) {
                return Result.failure(IllegalStateException("Failed to persist encrypted API key."))
            }
            hasKeyFlow.value = true
            Result.success(Unit)
        } catch (_: GeneralSecurityException) {
            Result.failure(IllegalStateException("Failed to encrypt API key."))
        }
    }

    override fun clearApiKey() {
        preferences
            .edit()
            .remove(KEY_CIPHERTEXT)
            .remove(KEY_IV)
            .commit()
        hasKeyFlow.value = false
    }

    private fun resetCorruptedState(
        exception: Exception,
        fallbackCause: String,
    ) {
        clearApiKey()
        val cause = exception::class.simpleName ?: fallbackCause
        degradedEventLogger.warn(
            LOG_TAG,
            "status=\"DEGRADED\" component=\"EncryptedApiKeyStore\" event=\"keystore_ciphertext_reset\" cause=\"$cause\"",
        )
    }

    private fun hasStoredPayload(): Boolean =
        !preferences.getString(KEY_CIPHERTEXT, null).isNullOrEmpty() &&
            !preferences.getString(KEY_IV, null).isNullOrEmpty()

    companion object {
        private const val LOG_TAG = "EncryptedApiKeyStore"
        const val PREFS_NAME = "dailydraft_secure_settings"
        const val KEY_CIPHERTEXT = "gemini_api_key_ciphertext"
        const val KEY_IV = "gemini_api_key_iv"
    }
}
