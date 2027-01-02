package com.dailydraft.app.di

import android.content.Context
import com.dailydraft.app.data.repository.EncryptedApiKeyStore
import com.dailydraft.app.data.repository.SharedPrefsModelSettingsRepository
import com.dailydraft.app.data.repository.SharedPrefsQuizSettingsRepository
import com.dailydraft.app.data.repository.SharedPrefsReminderSettingsRepository
import com.dailydraft.app.data.security.AesGcmCipher
import com.dailydraft.app.data.security.AndroidKeystoreAesGcmCipher
import com.dailydraft.app.data.work.AndroidDailyReminderNotifier
import com.dailydraft.app.data.work.DailyReminderNotifier
import com.dailydraft.app.data.work.WorkManagerDailyReminderScheduler
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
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
        degradedEventLogger: DegradedEventLogger,
    ): ApiKeyStore {
        val prefs = context.getSharedPreferences(EncryptedApiKeyStore.PREFS_NAME, Context.MODE_PRIVATE)
        return EncryptedApiKeyStore(prefs, cipher, degradedEventLogger)
    }

    @Provides
    @Singleton
    fun provideModelSettingsRepository(
        @ApplicationContext context: Context,
    ): ModelSettingsRepository {
        val prefs = context.getSharedPreferences(SharedPrefsModelSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        return SharedPrefsModelSettingsRepository(prefs)
    }

    @Provides
    @Singleton
    fun provideQuizSettingsRepository(
        @ApplicationContext context: Context,
        degradedEventLogger: DegradedEventLogger,
    ): QuizSettingsRepository {
        val prefs = context.getSharedPreferences(SharedPrefsQuizSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        return SharedPrefsQuizSettingsRepository(prefs, degradedEventLogger)
    }

    @Provides
    @Singleton
    fun provideReminderSettingsRepository(
        @ApplicationContext context: Context,
    ): ReminderSettingsRepository {
        val prefs = context.getSharedPreferences(SharedPrefsReminderSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        return SharedPrefsReminderSettingsRepository(prefs)
    }

    @Provides
    @Singleton
    fun provideDailyReminderScheduler(
        @ApplicationContext context: Context,
        clock: Clock,
    ): DailyReminderScheduler = WorkManagerDailyReminderScheduler(context, clock)

    @Provides
    @Singleton
    fun provideDailyReminderNotifier(
        @ApplicationContext context: Context,
        degradedEventLogger: DegradedEventLogger,
    ): DailyReminderNotifier = AndroidDailyReminderNotifier(context, degradedEventLogger)
}
