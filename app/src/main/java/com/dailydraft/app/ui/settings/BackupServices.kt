package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.BackupDocumentIo
import com.dailydraft.app.domain.backup.LocalBackupCoordinator
import javax.inject.Inject

class BackupServices
    @Inject
    constructor(
        val coordinator: LocalBackupCoordinator,
        val documentIo: BackupDocumentIo,
    )
