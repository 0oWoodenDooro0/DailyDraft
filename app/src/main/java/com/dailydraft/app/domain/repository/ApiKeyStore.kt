package com.dailydraft.app.domain.repository

import kotlinx.coroutines.flow.Flow

interface ApiKeyStore {
    fun observeHasApiKey(): Flow<Boolean>

    fun hasApiKey(): Boolean

    fun getApiKey(): String?

    fun saveApiKey(rawKey: String): Result<Unit>

    fun clearApiKey()
}
