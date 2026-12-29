package com.dailydraft.app.data.security

class EncryptedPayload(
    val ciphertext: ByteArray,
    val iv: ByteArray,
)

interface AesGcmCipher {
    fun encrypt(plaintext: ByteArray): EncryptedPayload

    fun decrypt(payload: EncryptedPayload): ByteArray
}
