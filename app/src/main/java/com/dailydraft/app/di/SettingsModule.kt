package com.dailydraft.app.di

import android.content.Context
import com.dailydraft.app.data.repository.EncryptedApiKeyStore
import com.dailydraft.app.data.repository.SharedPrefsModelSettingsRepository
import com.dailydraft.app.data.security.AesGcmCipher
import com.dailydraft.app.data.security.AndroidKeystoreAesGcmCipher
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {

    @Provides
    @Singleton
    fun provideAesGcmCipher(): AesGcmCipher = AndroidKeystoreAesGcmCipher()

    @Provides
    @Singleton
    fun provideApiKeyStore(
        @ApplicationContext context: Context,
        cipher: AesGcmCipher,
    ): ApiKeyStore {
        val prefs = context.getSharedPreferences(EncryptedApiKeyStore.PREFS_NAME, Context.MODE_PRIVATE)
        return EncryptedApiKeyStore(prefs, cipher)
    }

    @Provides
    @Singleton
    fun provideModelSettingsRepository(
        @ApplicationContext context: Context,
    ): ModelSettingsRepository {
        val prefs = context.getSharedPreferences(SharedPrefsModelSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        return SharedPrefsModelSettingsRepository(prefs)
    }
}
