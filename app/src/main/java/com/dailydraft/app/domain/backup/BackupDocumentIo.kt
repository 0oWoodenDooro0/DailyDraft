package com.dailydraft.app.domain.backup

interface BackupDocumentIo {
    suspend fun writeText(
        uriString: String,
        content: String,
    ): Result<Unit>

    suspend fun readText(uriString: String): Result<String>
}
