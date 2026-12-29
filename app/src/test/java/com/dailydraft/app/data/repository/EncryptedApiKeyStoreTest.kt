package com.dailydraft.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.security.AesGcmCipher
import com.dailydraft.app.data.security.EncryptedPayload
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
class EncryptedApiKeyStoreTest {
    private lateinit var prefs: SharedPreferences
    private lateinit var cipher: SoftwareAesGcmCipher
    private lateinit var degradedLogs: MutableList<Pair<String, String>>
    private lateinit var store: EncryptedApiKeyStore

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(EncryptedApiKeyStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        cipher = SoftwareAesGcmCipher()
        degradedLogs = mutableListOf()
        store =
            EncryptedApiKeyStore(
                preferences = prefs,
                cipher = cipher,
                degradedEventLogger =
                    DegradedEventLogger { tag, message ->
                        degradedLogs.add(tag to message)
                    },
            )
    }

    @Test
    fun encryptsKeyWithAesGcmNeverStoresPlaintextAndRoundTrips() =
        runTest {
            val rawKey = "AIzaSySecretTestKey-123456789"
            val result = store.saveApiKey("  $rawKey  ")

            assertTrue(result.isSuccess)
            assertTrue(store.hasApiKey())
            assertTrue(store.observeHasApiKey().first())

            val storedValues = prefs.all.values.map { it.toString() }
            assertTrue(storedValues.isNotEmpty())
            assertTrue(
                "Plaintext key must never appear in SharedPreferences",
                storedValues.none { it.contains(rawKey) },
            )
            val ciphertextEntry = prefs.getString(EncryptedApiKeyStore.KEY_CIPHERTEXT, null)
            val ivEntry = prefs.getString(EncryptedApiKeyStore.KEY_IV, null)
            assertNotNull(ciphertextEntry)
            assertNotNull(ivEntry)
            assertNotEquals(rawKey, ciphertextEntry)

            assertEquals(rawKey, store.getApiKey())
            assertTrue(degradedLogs.isEmpty())
        }

    @Test
    fun rejectsBlankOrWhitespaceOnlyApiKeyAndDoesNotLeakInput() {
        val emptyResult = store.saveApiKey("")
        val whitespaceResult = store.saveApiKey("   \t\n  ")

        assertTrue(emptyResult.isFailure)
        assertTrue(whitespaceResult.isFailure)
        assertFalse(store.hasApiKey())
        assertNull(store.getApiKey())
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun updatingKeyReplacesCiphertextWithNewIv() {
        assertTrue(store.saveApiKey("first-secret-key").isSuccess)
        val firstIv = prefs.getString(EncryptedApiKeyStore.KEY_IV, null)

        assertTrue(store.saveApiKey("second-secret-key").isSuccess)
        val secondIv = prefs.getString(EncryptedApiKeyStore.KEY_IV, null)

        assertNotEquals(firstIv, secondIv)
        assertEquals("second-secret-key", store.getApiKey())
    }

    @Test
    fun clearRemovesStoredCiphertextAndUpdatesState() =
        runTest {
            assertTrue(store.saveApiKey("key-to-clear").isSuccess)
            assertTrue(store.hasApiKey())

            store.clearApiKey()

            assertFalse(store.hasApiKey())
            assertFalse(store.observeHasApiKey().first())
            assertNull(store.getApiKey())
            assertFalse(prefs.contains(EncryptedApiKeyStore.KEY_CIPHERTEXT))
            assertFalse(prefs.contains(EncryptedApiKeyStore.KEY_IV))
            assertTrue(degradedLogs.isEmpty())
        }

    @Test
    fun emitsNonSecretDegradedLogAndClearsStateWhenDecryptThrowsGeneralSecurityException() =
        runTest {
            val rawKey = "AIzaSySecretKey-DoNotLog-98765"
            assertTrue(store.saveApiKey(rawKey).isSuccess)
            val storedCiphertext = requireNotNull(prefs.getString(EncryptedApiKeyStore.KEY_CIPHERTEXT, null))
            val storedIv = requireNotNull(prefs.getString(EncryptedApiKeyStore.KEY_IV, null))

            val sensitiveExceptionDetail = "sensitive-keystore-detail-$rawKey"
            val failingCipher =
                object : AesGcmCipher {
                    override fun encrypt(plaintext: ByteArray): EncryptedPayload = cipher.encrypt(plaintext)

                    override fun decrypt(payload: EncryptedPayload): ByteArray =
                        throw AEADBadTagException(sensitiveExceptionDetail)
                }
            val failingStore =
                EncryptedApiKeyStore(
                    preferences = prefs,
                    cipher = failingCipher,
                    degradedEventLogger =
                        DegradedEventLogger { tag, message ->
                            degradedLogs.add(tag to message)
                        },
                )

            assertNull(failingStore.getApiKey())
            assertFalse(failingStore.hasApiKey())
            assertFalse(failingStore.observeHasApiKey().first())
            assertFalse(prefs.contains(EncryptedApiKeyStore.KEY_CIPHERTEXT))
            assertFalse(prefs.contains(EncryptedApiKeyStore.KEY_IV))

            assertEquals(1, degradedLogs.size)
            val (tag, message) = degradedLogs.single()
            assertEquals("EncryptedApiKeyStore", tag)
            assertTrue(message.contains("status=\"DEGRADED\""))
            assertTrue(message.contains("cause=\"AEADBadTagException\""))
            assertFalse(tag.contains(rawKey))
            assertFalse(message.contains(rawKey))
            assertFalse(message.contains(storedCiphertext))
            assertFalse(message.contains(storedIv))
            assertFalse(message.contains(sensitiveExceptionDetail))

            assertNull(failingStore.getApiKey())
            assertEquals(1, degradedLogs.size)
        }

    @Test
    fun handlesCorruptedCiphertextGracefullyWithoutReturningGarbageOrKey() {
        val rawKey = "real-key-value"
        assertTrue(store.saveApiKey(rawKey).isSuccess)
        val corruptedCiphertext = "corrupted!!!"
        val storedIv = requireNotNull(prefs.getString(EncryptedApiKeyStore.KEY_IV, null))
        prefs.edit().putString(EncryptedApiKeyStore.KEY_CIPHERTEXT, corruptedCiphertext).commit()

        assertNull(store.getApiKey())
        assertFalse(store.hasApiKey())
        assertEquals(1, degradedLogs.size)
        val (tag, message) = degradedLogs.single()
        assertEquals("EncryptedApiKeyStore", tag)
        assertTrue(message.contains("status=\"DEGRADED\""))
        assertTrue(message.contains("cause=\"IllegalArgumentException\""))
        assertFalse(message.contains(rawKey))
        assertFalse(message.contains(corruptedCiphertext))
        assertFalse(message.contains(storedIv))
    }

    private class SoftwareAesGcmCipher : AesGcmCipher {
        private val secretKey: SecretKey =
            KeyGenerator
                .getInstance("AES")
                .apply {
                    init(256)
                }.generateKey()

        override fun encrypt(plaintext: ByteArray): EncryptedPayload {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            return EncryptedPayload(
                ciphertext = cipher.doFinal(plaintext),
                iv = cipher.iv,
            )
        }

        override fun decrypt(payload: EncryptedPayload): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, payload.iv))
            return cipher.doFinal(payload.ciphertext)
        }
    }
}
