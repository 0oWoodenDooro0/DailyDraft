package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.BackupDatabaseSnapshot
import com.dailydraft.app.domain.backup.BackupDocumentIo
import com.dailydraft.app.domain.backup.BackupSettings
import com.dailydraft.app.domain.backup.LocalBackupCoordinator
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupStore
import com.dailydraft.app.domain.backup.LocalBackupValidator
import com.dailydraft.app.domain.backup.LocalBackupValidatorTest
import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.ReviewAiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var modelSettingsRepository: FakeModelSettingsRepository
    private lateinit var aiClient: FakeReviewAiClient
    private lateinit var reminderSettingsRepository: FakeReminderSettingsRepository
    private lateinit var reminderScheduler: RecordingReminderScheduler
    private lateinit var backupStore: FakeBackupStore
    private lateinit var documentIo: FakeBackupDocumentIo
    private lateinit var degradedEventLogger: RecordingDegradedEventLogger
    private val zoneId: ZoneId = ZoneId.of("Asia/Taipei")
    private val fixedClock: Clock = Clock.fixed(Instant.parse("2026-12-29T01:30:00Z"), zoneId)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        apiKeyStore = FakeApiKeyStore(initialKey = null)
        modelSettingsRepository = FakeModelSettingsRepository(ReviewSettings())
        aiClient = FakeReviewAiClient()
        reminderSettingsRepository = FakeReminderSettingsRepository(ReminderSettings())
        reminderScheduler = RecordingReminderScheduler()
        backupStore = FakeBackupStore()
        documentIo = FakeBackupDocumentIo()
        degradedEventLogger = RecordingDegradedEventLogger()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createBackupCoordinator() =
        LocalBackupCoordinator(
            localBackupStore = backupStore,
            modelSettingsRepository = modelSettingsRepository,
            reminderSettingsRepository = reminderSettingsRepository,
            dailyReminderScheduler = reminderScheduler,
            degradedEventLogger = DegradedEventLogger { _, _ -> },
            clock = fixedClock,
            zoneId = zoneId,
        )

    private fun createViewModel() =
        SettingsViewModel(
            apiKeyStore = apiKeyStore,
            modelSettingsRepository = modelSettingsRepository,
            reviewAiClient = aiClient,
            reminderSettingsRepository = reminderSettingsRepository,
            dailyReminderScheduler = reminderScheduler,
            localBackupCoordinator = createBackupCoordinator(),
            backupDocumentIo = documentIo,
            degradedEventLogger = degradedEventLogger,
        )

    @Test
    fun loadsSavedKeyStatusWithoutEchoingRawKeyAndLoadsModelIds() {
        apiKeyStore = FakeApiKeyStore("AIzaSyExistingSavedKey")
        modelSettingsRepository =
            FakeModelSettingsRepository(
                ReviewSettings(standardModelId = "custom-std", deeperModelId = "custom-deep"),
            )
        reminderSettingsRepository =
            FakeReminderSettingsRepository(
                ReminderSettings(enabled = true, hour = 8, minute = 5),
            )

        val viewModel = createViewModel()

        val state = viewModel.uiState.value
        assertTrue(state.hasSavedApiKey)
        assertEquals("", state.apiKeyInput)
        assertEquals("custom-std", state.standardModelId)
        assertEquals("custom-deep", state.deeperModelId)
        assertTrue(state.reminderEnabled)
        assertEquals(8, state.reminderHour)
        assertEquals(5, state.reminderMinute)
        assertEquals("08:05", state.reminderTimeFormatted)
    }

    @Test
    fun savesApiKeyClearsInputFieldAndUpdatesStatus() {
        val viewModel = createViewModel()

        viewModel.onApiKeyAction(ApiKeyAction.InputChanged("  AIzaSyNewKey123  "))
        viewModel.onApiKeyAction(ApiKeyAction.Save)

        val state = viewModel.uiState.value
        assertTrue(state.hasSavedApiKey)
        assertEquals("", state.apiKeyInput)
        assertEquals("AIzaSyNewKey123", apiKeyStore.getApiKey())
        assertEquals(FeedbackTone.SUCCESS, state.apiKeyFeedback?.tone)
        assertFalse(
            state.apiKeyFeedback
                ?.message
                .orEmpty()
                .contains("AIzaSyNewKey123"),
        )
    }

    @Test
    fun rejectsBlankOrWhitespaceApiKeyWithErrorFeedback() {
        val viewModel = createViewModel()

        viewModel.onApiKeyAction(ApiKeyAction.InputChanged("   \t "))
        viewModel.onApiKeyAction(ApiKeyAction.Save)

        val state = viewModel.uiState.value
        assertFalse(state.hasSavedApiKey)
        assertNull(apiKeyStore.getApiKey())
        assertEquals(FeedbackTone.ERROR, state.apiKeyFeedback?.tone)
    }

    @Test
    fun clearApiKeyRemovesStoredKeyAndResetsConnectionFeedback() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSySavedKey")
            val viewModel = createViewModel()

            viewModel.onTestConnection()
            advanceUntilIdle()
            assertNotNull(viewModel.uiState.value.connectionTestFeedback)

            viewModel.onApiKeyAction(ApiKeyAction.Clear)

            val state = viewModel.uiState.value
            assertFalse(state.hasSavedApiKey)
            assertNull(apiKeyStore.getApiKey())
            assertNull(state.connectionTestFeedback)
            assertEquals(FeedbackTone.SUCCESS, state.apiKeyFeedback?.tone)
        }

    @Test
    fun savesValidModelOverridesRejectsBlankAndResetsDefaults() {
        val viewModel = createViewModel()

        viewModel.onModelAction(ModelAction.StandardIdChanged("  "))
        viewModel.onModelAction(ModelAction.Save)
        assertEquals(
            FeedbackTone.ERROR,
            viewModel.uiState.value.modelFeedback
                ?.tone,
        )
        assertEquals(ReviewSettings(), modelSettingsRepository.getSettings())

        viewModel.onModelAction(ModelAction.StandardIdChanged("  gemini-alt-lite  "))
        viewModel.onModelAction(ModelAction.DeeperIdChanged("  gemini-alt-flash  "))
        viewModel.onModelAction(ModelAction.Save)
        assertEquals("gemini-alt-lite", viewModel.uiState.value.standardModelId)
        assertEquals("gemini-alt-flash", viewModel.uiState.value.deeperModelId)
        assertEquals(
            FeedbackTone.SUCCESS,
            viewModel.uiState.value.modelFeedback
                ?.tone,
        )

        viewModel.onModelAction(ModelAction.ResetDefaults)
        assertEquals("gemini-3.5-flash-lite", viewModel.uiState.value.standardModelId)
        assertEquals("gemini-3-flash-preview", viewModel.uiState.value.deeperModelId)
        assertEquals(ReviewSettings(), modelSettingsRepository.getSettings())
    }

    @Test
    fun testConnectionVerifiesBothConfiguredModelsAndReportsLatencies() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSyLiveKey")
            val viewModel = createViewModel()

            viewModel.onTestConnection()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    "AIzaSyLiveKey" to "gemini-3.5-flash-lite",
                    "AIzaSyLiveKey" to "gemini-3-flash-preview",
                ),
                aiClient.calls,
            )
            val feedback = viewModel.uiState.value.connectionTestFeedback
            assertEquals(FeedbackTone.SUCCESS, feedback?.tone)
            assertTrue(feedback!!.message.contains("gemini-3.5-flash-lite"))
            assertTrue(feedback.message.contains("gemini-3-flash-preview"))
            assertFalse(feedback.message.contains("AIzaSyLiveKey"))
        }

    @Test
    fun testConnectionPrefersUnsavedTypedKeyAndNeverLeaksItOnFailure() =
        runTest {
            aiClient.nextResult = ConnectionTestResult.Failure(ReviewAiError.InvalidApiKey)
            val viewModel = createViewModel()

            viewModel.onApiKeyAction(ApiKeyAction.InputChanged("AIzaSyTypedUnsavedKey"))
            viewModel.onTestConnection()
            advanceUntilIdle()

            assertEquals(listOf("AIzaSyTypedUnsavedKey" to "gemini-3.5-flash-lite"), aiClient.calls)
            val feedback = viewModel.uiState.value.connectionTestFeedback
            assertEquals(FeedbackTone.ERROR, feedback?.tone)
            assertFalse(feedback!!.message.contains("AIzaSyTypedUnsavedKey"))
        }

    @Test
    fun testConnectionWithoutAnyKeyReportsErrorWithoutCallingClient() =
        runTest {
            val viewModel = createViewModel()

            viewModel.onTestConnection()
            advanceUntilIdle()

            assertTrue(aiClient.calls.isEmpty())
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.connectionTestFeedback
                    ?.tone,
            )
        }

    @Test
    fun testConnectionChecksDeeperModelFailureClearly() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSyLiveKey")
            aiClient.resultsByModel["gemini-3-flash-preview"] =
                ConnectionTestResult.Failure(ReviewAiError.InvalidModel("gemini-3-flash-preview"))
            val viewModel = createViewModel()

            viewModel.onTestConnection()
            advanceUntilIdle()

            val feedback = viewModel.uiState.value.connectionTestFeedback
            assertEquals(FeedbackTone.ERROR, feedback?.tone)
            assertTrue(feedback!!.message.contains("Deeper"))
            assertTrue(feedback.message.contains("gemini-3-flash-preview"))
        }

    @Test
    fun togglingReminderOnAndOffPersistsAndUpdatesSchedule() {
        val viewModel = createViewModel()

        viewModel.onReminderAction(ReminderAction.EnabledChanged(true))
        assertTrue(viewModel.uiState.value.reminderEnabled)
        assertFalse(viewModel.uiState.value.showReminderPermissionWarning)
        assertEquals(
            ReminderSettings(enabled = true, hour = 21, minute = 0),
            reminderSettingsRepository.getReminderSettings(),
        )
        assertEquals(listOf(ReminderSettings(enabled = true, hour = 21, minute = 0)), reminderScheduler.scheduledNext)
        assertEquals(
            FeedbackTone.SUCCESS,
            viewModel.uiState.value.reminderFeedback
                ?.tone,
        )

        viewModel.onReminderAction(ReminderAction.EnabledChanged(false))
        assertFalse(viewModel.uiState.value.reminderEnabled)
        assertEquals(
            ReminderSettings(enabled = false, hour = 21, minute = 0),
            reminderSettingsRepository.getReminderSettings(),
        )
        assertEquals(1, reminderScheduler.cancelCount)
    }

    @Test
    fun updatingReminderTimeSavesAndReschedulesOnlyWhenEnabled() {
        val viewModel = createViewModel()

        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 19, minute = 45))
        assertEquals(19, viewModel.uiState.value.reminderHour)
        assertEquals(45, viewModel.uiState.value.reminderMinute)
        assertEquals("19:45", viewModel.uiState.value.reminderTimeFormatted)
        assertEquals(
            ReminderSettings(enabled = false, hour = 19, minute = 45),
            reminderSettingsRepository.getReminderSettings(),
        )
        assertTrue(reminderScheduler.scheduledNext.isEmpty())

        viewModel.onReminderAction(ReminderAction.EnabledChanged(true))
        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 20, minute = 15))
        assertEquals("20:15", viewModel.uiState.value.reminderTimeFormatted)
        assertEquals(
            ReminderSettings(enabled = true, hour = 20, minute = 15),
            reminderScheduler.scheduledNext.last(),
        )
    }

    @Test
    fun updatingReminderTimeRejectsOutOfRangeValues() {
        val viewModel = createViewModel()

        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 25, minute = 0))
        assertEquals(
            FeedbackTone.ERROR,
            viewModel.uiState.value.reminderFeedback
                ?.tone,
        )
        assertEquals(ReminderSettings(), reminderSettingsRepository.getReminderSettings())
        assertTrue(reminderScheduler.scheduledNext.isEmpty())

        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 21, minute = 60))
        assertEquals(
            FeedbackTone.ERROR,
            viewModel.uiState.value.reminderFeedback
                ?.tone,
        )
        assertEquals(ReminderSettings(), reminderSettingsRepository.getReminderSettings())
    }

    @Test
    fun notificationPermissionDeniedKeepsReminderDisabledAndShowsWarning() {
        reminderSettingsRepository =
            FakeReminderSettingsRepository(
                ReminderSettings(enabled = true, hour = 21, minute = 0),
            )
        val viewModel = createViewModel()

        viewModel.onReminderAction(ReminderAction.PermissionDenied)

        val state = viewModel.uiState.value
        assertFalse(state.reminderEnabled)
        assertTrue(state.showReminderPermissionWarning)
        assertFalse(reminderSettingsRepository.getReminderSettings().enabled)
        assertEquals(1, reminderScheduler.cancelCount)

        viewModel.onReminderAction(ReminderAction.NotificationPermissionChanged(isGranted = true))
        assertFalse(viewModel.uiState.value.showReminderPermissionWarning)
    }

    @Test
    fun exportBackupWritesSecretFreeJsonAndReportsSuccess() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSySuperSecretSentinel")
            val doc = LocalBackupValidatorTest.validDocument()
            backupStore.snapshot =
                BackupDatabaseSnapshot(
                    doc.diaryEntries,
                    doc.reviews,
                    doc.vocabularyItems,
                    doc.vocabularyUsages,
                    doc.weeklyDigests,
                )
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertEquals(FeedbackTone.SUCCESS, state.backupFeedback?.tone)
            val written = documentIo.written["content://backup.json"]
            assertNotNull(written)
            assertFalse(written!!.contains("AIzaSySuperSecretSentinel"))
            assertFalse(written.contains("apiKey", ignoreCase = true))
            assertEquals("dailydraft-backup-2026-12-29.json", viewModel.suggestedBackupFileName())
        }

    @Test
    fun exportPlainTextDiaryWritesChronologicalTextAndHandlesIoFailure() =
        runTest {
            backupStore.entries =
                listOf(
                    DiaryEntry(
                        1L,
                        "Evening study notes.",
                        3,
                        ReviewStatus.DRAFT,
                        null,
                        fixedClock.millis(),
                        fixedClock.millis(),
                    ),
                )
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportPlainText("content://diary.txt"))
            advanceUntilIdle()

            assertEquals(
                FeedbackTone.SUCCESS,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )
            assertTrue(documentIo.written["content://diary.txt"].orEmpty().contains("Evening study notes."))
            assertEquals("dailydraft-diary-2026-12-29.txt", viewModel.suggestedDiaryTextFileName())

            documentIo.writeFailure = IOException("storage full")
            viewModel.onBackupAction(BackupAction.ExportPlainText("content://diary2.txt"))
            advanceUntilIdle()
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )
        }

    @Test
    fun restorePreviewCancelAndConfirmPreserveApiKeyAndSyncRestoredSettings() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSyKeepMyKey")
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    settings = BackupSettings("restored-std", "restored-deep", true, 18, 45),
                )
            documentIo.readable["content://valid.json"] = LocalBackupValidator.encode(doc)
            val viewModel = createViewModel()

            // Selecting a valid file opens preview WITHOUT replacing DB yet
            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://valid.json"))
            advanceUntilIdle()

            val preview = viewModel.uiState.value.pendingRestorePreview
            assertNotNull(preview)
            assertEquals(2, preview!!.summary.entryCount)
            assertEquals(2, preview.summary.reviewCount)
            assertEquals(1, preview.summary.vocabularyCount)
            assertEquals(1, preview.summary.weeklyDigestCount)
            assertEquals(0, backupStore.replaceCalls)

            // Dismissing preview cancels without touching DB or API key
            viewModel.onBackupAction(BackupAction.DismissRestorePreview)
            assertNull(viewModel.uiState.value.pendingRestorePreview)
            assertEquals(0, backupStore.replaceCalls)
            assertEquals("AIzaSyKeepMyKey", apiKeyStore.getApiKey())

            // Re-select and confirm restore
            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://valid.json"))
            advanceUntilIdle()
            viewModel.onBackupAction(BackupAction.ConfirmRestore)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.pendingRestorePreview)
            assertEquals(1, backupStore.replaceCalls)
            assertEquals("restored-std", state.standardModelId)
            assertEquals("restored-deep", state.deeperModelId)
            assertTrue(state.reminderEnabled)
            assertEquals(18, state.reminderHour)
            assertEquals(45, state.reminderMinute)
            assertEquals("18:45", state.reminderTimeFormatted)
            assertTrue(state.hasSavedApiKey)
            assertEquals("AIzaSyKeepMyKey", apiKeyStore.getApiKey())
            assertEquals(FeedbackTone.SUCCESS, state.backupFeedback?.tone)
            assertEquals(
                listOf(ReminderSettings(enabled = true, hour = 18, minute = 45)),
                reminderScheduler.scheduledNext,
            )
        }

    @Test
    fun invalidBackupFileIsRejectedWithoutOpeningConfirmationOrMutatingDb() =
        runTest {
            documentIo.readable["content://corrupt.json"] = "{corrupt"
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://corrupt.json"))
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.pendingRestorePreview)
            assertEquals(0, backupStore.replaceCalls)
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )
        }

    @Test
    fun confirmRestoreRefreshesPersistedSettingsWhenReminderPersistenceFails() =
        runTest {
            modelSettingsRepository =
                FakeModelSettingsRepository(
                    ReviewSettings(standardModelId = "old-std", deeperModelId = "old-deep"),
                )
            reminderSettingsRepository =
                FakeReminderSettingsRepository(
                    ReminderSettings(enabled = false, hour = 21, minute = 0),
                ).apply {
                    saveFailure = IllegalStateException("Failed to persist reminder settings.")
                }
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    settings = BackupSettings("restored-std", "restored-deep", true, 7, 30),
                )
            documentIo.readable["content://partial-fail.json"] = LocalBackupValidator.encode(doc)
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://partial-fail.json"))
            advanceUntilIdle()
            viewModel.onBackupAction(BackupAction.ConfirmRestore)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertEquals(FeedbackTone.ERROR, state.backupFeedback?.tone)
            assertEquals("restored-std", state.standardModelId)
            assertEquals("restored-deep", state.deeperModelId)
            assertFalse(state.reminderEnabled)
            assertEquals(21, state.reminderHour)
            assertEquals(0, state.reminderMinute)
        }

    @Test
    fun confirmRestoreRefreshesReminderAndModelSettingsWhenSchedulingFails() =
        runTest {
            modelSettingsRepository =
                FakeModelSettingsRepository(
                    ReviewSettings(standardModelId = "old-std", deeperModelId = "old-deep"),
                )
            reminderSettingsRepository =
                FakeReminderSettingsRepository(
                    ReminderSettings(enabled = false, hour = 21, minute = 0),
                )
            reminderScheduler.scheduleFailure = IllegalStateException("WorkManager unavailable")
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    settings = BackupSettings("restored-std", "restored-deep", true, 7, 30),
                )
            documentIo.readable["content://schedule-fail.json"] = LocalBackupValidator.encode(doc)
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://schedule-fail.json"))
            advanceUntilIdle()
            viewModel.onBackupAction(BackupAction.ConfirmRestore)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertEquals(FeedbackTone.ERROR, state.backupFeedback?.tone)
            assertEquals("restored-std", state.standardModelId)
            assertEquals("restored-deep", state.deeperModelId)
            assertTrue(state.reminderEnabled)
            assertEquals(7, state.reminderHour)
            assertEquals(30, state.reminderMinute)
            assertEquals("07:30", state.reminderTimeFormatted)
        }

    private class FakeBackupStore : LocalBackupStore {
        var snapshot = BackupDatabaseSnapshot(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        var entries: List<DiaryEntry> = emptyList()
        var reviews: List<Review> = emptyList()
        var replaceCalls = 0
        var readSnapshotCalls = 0
        var readSnapshotFailure: Throwable? = null
        var readEntriesFailure: Throwable? = null

        override suspend fun readSnapshot(): BackupDatabaseSnapshot {
            readSnapshotCalls++
            readSnapshotFailure?.let { throw it }
            return snapshot
        }

        override suspend fun replaceAll(document: LocalBackupDocument) {
            replaceCalls++
            snapshot =
                BackupDatabaseSnapshot(
                    document.diaryEntries,
                    document.reviews,
                    document.vocabularyItems,
                    document.vocabularyUsages,
                    document.weeklyDigests,
                )
        }

        override suspend fun readEntriesAndReviews(): Pair<List<DiaryEntry>, List<Review>> {
            readEntriesFailure?.let { throw it }
            return entries to reviews
        }
    }

    private class FakeBackupDocumentIo : BackupDocumentIo {
        val written = mutableMapOf<String, String>()
        val readable = mutableMapOf<String, String>()
        var writeFailure: Throwable? = null
        var readTextCalls = 0
        var readTextException: Throwable? = null

        override suspend fun writeText(
            uriString: String,
            content: String,
        ): Result<Unit> {
            writeFailure?.let { return Result.failure(it) }
            written[uriString] = content
            return Result.success(Unit)
        }

        override suspend fun readText(uriString: String): Result<String> {
            readTextCalls++
            readTextException?.let { throw it }
            val text =
                readable[uriString]
                    ?: return Result.failure(IOException("Missing file"))
            return Result.success(text)
        }
    }

    private class RecordingDegradedEventLogger : DegradedEventLogger {
        val events = mutableListOf<Pair<String, String>>()

        override fun warn(
            tag: String,
            message: String,
        ) {
            events.add(tag to message)
        }

        fun settingsDegradedEvents(): List<String> =
            events
                .filter { it.first == "SettingsViewModel" }
                .map { it.second }
    }

    @Test
    fun unexpectedExportJsonExceptionLogsNonSecretDegradedEventAndClearsBusyFlag() =
        runTest {
            backupStore.readSnapshotFailure = IllegalStateException("AIzaSyLeakSentinel")
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertEquals(FeedbackTone.ERROR, state.backupFeedback?.tone)
            assertEquals(
                listOf(
                    "status=\"DEGRADED\" event=\"backup_export_json_failed\" cause=\"IllegalStateException\"",
                ),
                degradedEventLogger.settingsDegradedEvents(),
            )
            assertTrue(
                degradedEventLogger.events.none { it.second.contains("AIzaSyLeakSentinel") },
            )
        }

    @Test
    fun unexpectedExportPlainTextExceptionLogsNonSecretDegradedEventAndClearsBusyFlag() =
        runTest {
            backupStore.readEntriesFailure = IllegalStateException("AIzaSyLeakSentinel")
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportPlainText("content://diary.txt"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertEquals(FeedbackTone.ERROR, state.backupFeedback?.tone)
            assertEquals(
                listOf(
                    "status=\"DEGRADED\" event=\"backup_export_plain_text_failed\" cause=\"IllegalStateException\"",
                ),
                degradedEventLogger.settingsDegradedEvents(),
            )
            assertTrue(
                degradedEventLogger.events.none { it.second.contains("AIzaSyLeakSentinel") },
            )
        }

    @Test
    fun unexpectedRestoreSelectionExceptionLogsNonSecretDegradedEventAndKeepsPreviewEmpty() =
        runTest {
            documentIo.readTextException = IllegalStateException("AIzaSyLeakSentinel")
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://backup.json"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertNull(state.pendingRestorePreview)
            assertEquals(FeedbackTone.ERROR, state.backupFeedback?.tone)
            assertEquals(
                listOf(
                    "status=\"DEGRADED\" event=\"backup_restore_preview_failed\" cause=\"IllegalStateException\"",
                ),
                degradedEventLogger.settingsDegradedEvents(),
            )
            assertTrue(
                degradedEventLogger.events.none { it.second.contains("AIzaSyLeakSentinel") },
            )
        }

    @Test
    fun expectedBackupFailuresDoNotEmitDegradedEvents() =
        runTest {
            documentIo.writeFailure = IOException("storage full")
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://missing.json"))
            advanceUntilIdle()
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )

            assertTrue(degradedEventLogger.settingsDegradedEvents().isEmpty())
        }

    @Test
    fun cancellationDuringBackupExportAndRestoreIsNotLoggedAsDegraded() =
        runTest {
            backupStore.readSnapshotFailure = CancellationException("cancelled")
            val exportViewModel = createViewModel()

            exportViewModel.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()

            assertEquals(1, backupStore.readSnapshotCalls)
            assertNull(exportViewModel.uiState.value.backupFeedback)
            assertTrue(degradedEventLogger.settingsDegradedEvents().isEmpty())

            documentIo.readTextException = CancellationException("cancelled")
            val restoreViewModel = createViewModel()

            restoreViewModel.onBackupAction(BackupAction.SelectFileForRestore("content://backup.json"))
            advanceUntilIdle()

            assertEquals(1, documentIo.readTextCalls)
            assertNull(restoreViewModel.uiState.value.backupFeedback)
            assertTrue(degradedEventLogger.settingsDegradedEvents().isEmpty())
        }

    private class FakeApiKeyStore(
        initialKey: String?,
    ) : ApiKeyStore {
        private var key: String? = initialKey
        private val flow = MutableStateFlow(initialKey != null)

        override fun observeHasApiKey(): Flow<Boolean> = flow

        override fun hasApiKey(): Boolean = key != null

        override fun getApiKey(): String? = key

        override fun saveApiKey(rawKey: String): Result<Unit> {
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("API key cannot be blank."))
            key = trimmed
            flow.value = true
            return Result.success(Unit)
        }

        override fun clearApiKey() {
            key = null
            flow.value = false
        }
    }

    private class FakeModelSettingsRepository(
        initial: ReviewSettings,
    ) : ModelSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeSettings(): Flow<ReviewSettings> = flow

        override fun getSettings(): ReviewSettings = flow.value

        override fun saveSettings(
            standardModelId: String,
            deeperModelId: String,
        ): Result<ReviewSettings> {
            val std = standardModelId.trim()
            val deep = deeperModelId.trim()
            if (!ReviewSettings.isValidModelId(std) || !ReviewSettings.isValidModelId(deep)) {
                return Result.failure(IllegalArgumentException("Model ID is blank or invalid."))
            }
            val updated = ReviewSettings(std, deep)
            flow.value = updated
            return Result.success(updated)
        }

        override fun resetToDefaults(): ReviewSettings {
            val defaults = ReviewSettings()
            flow.value = defaults
            return defaults
        }
    }

    private class FakeReminderSettingsRepository(
        initial: ReminderSettings,
    ) : ReminderSettingsRepository {
        private val flow = MutableStateFlow(initial)
        var saveFailure: Throwable? = null

        override fun observeReminderSettings(): Flow<ReminderSettings> = flow

        override fun getReminderSettings(): ReminderSettings = flow.value

        override fun saveReminderSettings(settings: ReminderSettings) {
            saveFailure?.let { throw it }
            require(ReminderSettings.isValidTime(settings.hour, settings.minute)) {
                "Reminder time out of range."
            }
            flow.value = settings
        }
    }

    private class RecordingReminderScheduler : DailyReminderScheduler {
        val scheduledNext = mutableListOf<ReminderSettings>()
        val scheduledTomorrow = mutableListOf<ReminderSettings>()
        var cancelCount = 0
        var scheduleFailure: Throwable? = null

        override fun scheduleNext(settings: ReminderSettings) {
            scheduleFailure?.let { throw it }
            scheduledNext.add(settings)
        }

        override fun scheduleTomorrow(settings: ReminderSettings) {
            scheduledTomorrow.add(settings)
        }

        override fun cancel() {
            cancelCount++
        }
    }

    private class FakeReviewAiClient : ReviewAiClient {
        val calls = mutableListOf<Pair<String, String>>()
        var nextResult: ConnectionTestResult? = null
        val resultsByModel = mutableMapOf<String, ConnectionTestResult>()

        override suspend fun reviewEntry(
            textSnapshot: String,
            depth: ReviewDepth,
        ): ReviewAiResult = ReviewAiResult.Failure(ReviewAiError.UnknownError(detail = "Unused"))

        override suspend fun testConnection(
            apiKey: String,
            modelId: String,
        ): ConnectionTestResult {
            calls.add(apiKey to modelId)
            return resultsByModel[modelId]
                ?: nextResult
                ?: ConnectionTestResult.Success(modelId = modelId, latencyMs = 123L)
        }
    }
}
