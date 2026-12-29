package com.dailydraft.app.di

import com.dailydraft.app.data.remote.GeminiDigestClient
import com.dailydraft.app.data.remote.GeminiRestTransport
import com.dailydraft.app.data.repository.RoomWeeklyDigestRepository
import com.dailydraft.app.domain.digest.DigestAiClient
import com.dailydraft.app.domain.digest.WeeklyDigestCoordinator
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.WeeklyDigestRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DigestModule {
    @Binds
    @Singleton
    abstract fun bindWeeklyDigestRepository(impl: RoomWeeklyDigestRepository): WeeklyDigestRepository

    companion object {
        @Provides
        @Singleton
        fun provideDigestAiClient(
            transport: GeminiRestTransport,
            apiKeyStore: ApiKeyStore,
            modelSettingsRepository: ModelSettingsRepository,
        ): DigestAiClient =
            GeminiDigestClient(
                transport = transport,
                apiKeyStore = apiKeyStore,
                modelSettingsRepository = modelSettingsRepository,
            )

        @Provides
        @Singleton
        fun provideWeeklyDigestCoordinator(
            journalRepository: JournalRepository,
            reviewRepository: ReviewRepository,
            weeklyDigestRepository: WeeklyDigestRepository,
            digestAiClient: DigestAiClient,
            degradedEventLogger: DegradedEventLogger,
            clock: Clock,
            zoneId: ZoneId,
        ): WeeklyDigestCoordinator =
            WeeklyDigestCoordinator(
                journalRepository = journalRepository,
                reviewRepository = reviewRepository,
                weeklyDigestRepository = weeklyDigestRepository,
                digestAiClient = digestAiClient,
                degradedEventLogger = degradedEventLogger,
                clock = clock,
                zoneId = zoneId,
            )
    }
}
