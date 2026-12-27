package com.dailydraft.app.di

import com.dailydraft.app.data.repository.RoomJournalRepository
import com.dailydraft.app.domain.repository.JournalRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindJournalRepository(impl: RoomJournalRepository): JournalRepository
}
