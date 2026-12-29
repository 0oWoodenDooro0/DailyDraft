package com.dailydraft.app.di

import com.dailydraft.app.data.remote.GeminiRestTransport
import com.dailydraft.app.data.remote.GeminiReviewClient
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.review.ReviewAiClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    @Provides
    @Singleton
    fun provideGeminiRestTransport(okHttpClient: OkHttpClient): GeminiRestTransport =
        GeminiRestTransport(okHttpClient = okHttpClient)

    @Provides
    @Singleton
    fun provideReviewAiClient(
        transport: GeminiRestTransport,
        apiKeyStore: ApiKeyStore,
        modelSettingsRepository: ModelSettingsRepository,
    ): ReviewAiClient =
        GeminiReviewClient(
            transport = transport,
            apiKeyStore = apiKeyStore,
            modelSettingsRepository = modelSettingsRepository,
        )
}
