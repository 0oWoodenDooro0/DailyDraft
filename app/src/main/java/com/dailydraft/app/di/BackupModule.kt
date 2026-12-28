package com.dailydraft.app.di

import com.dailydraft.app.data.backup.AndroidDocumentIo
import com.dailydraft.app.data.backup.RoomLocalBackupStore
import com.dailydraft.app.domain.backup.BackupDocumentIo
import com.dailydraft.app.domain.backup.LocalBackupStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BackupModule {

    @Binds
    @Singleton
    abstract fun bindLocalBackupStore(impl: RoomLocalBackupStore): LocalBackupStore

    @Binds
    @Singleton
    abstract fun bindBackupDocumentIo(impl: AndroidDocumentIo): BackupDocumentIo
}
