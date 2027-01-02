package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.BackupDatabaseSnapshot
import com.dailydraft.app.domain.backup.BackupDocumentIo
import com.dailydraft.app.domain.backup.BackupQuizSettings
import com.dailydraft.app.domain.backup.BackupReminderSettings
import com.dailydraft.app.domain.backup.LocalBackupCoordinator
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupStore
import com.dailydraft.app.domain.backup.LocalBackupValidator
import com.dailydraft.app.domain.backup.LocalBackupValidatorTest
import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.quiz.CategoryDifficultyCoordinator
import com.dailydraft.app.domain.quiz.GeneratedDailyQuiz
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.QuizGenerationContext
import com.dailydraft.app.domain.quiz.TranslationEvaluationResult
import com.dailydraft.app.domain.quiz.VocabularyLookupItem
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
    private lateinit var dailyQuizRepository: FakeDailyQuizRepository
    private lateinit var categoryDifficultyRepository: FakeCategoryDifficultyRepository
    private lateinit var quizSettingsRepository: FakeQuizSettingsRepository
    private lateinit var quizAiClient: FakeQuizAiClient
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
        dailyQuizRepository = FakeDailyQuizRepository()
        categoryDifficultyRepository = FakeCategoryDifficultyRepository()
        quizSettingsRepository = FakeQuizSettingsRepository(QuizSettings())
        quizAiClient = FakeQuizAiClient()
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
            quizSettingsRepository = quizSettingsRepository,
            reminderSettingsRepository = reminderSettingsRepository,
            dailyReminderScheduler = reminderScheduler,
            degradedEventLogger = degradedEventLogger,
            clock = fixedClock,
            zoneId = zoneId,
        )

    private fun createCategoryDifficultyCoordinator() =
        CategoryDifficultyCoordinator(
            dailyQuizRepository = dailyQuizRepository,
            categoryDifficultyRepository = categoryDifficultyRepository,
            quizSettingsRepository = quizSettingsRepository,
            transactionRunner = TransactionRunner.Direct,
            clock = fixedClock,
        )

    private fun createViewModel() =
        SettingsViewModel(
            apiKeyStore = apiKeyStore,
            quizSettingsRepository = quizSettingsRepository,
            quizAiClient = quizAiClient,
            reminderSettingsRepository = reminderSettingsRepository,
            dailyReminderScheduler = reminderScheduler,
            backupServices = BackupServices(createBackupCoordinator(), documentIo),
            categoryDifficultyCoordinator = createCategoryDifficultyCoordinator(),
            degradedEventLogger = degradedEventLogger,
        )

    @Test
    fun loadsSavedKeyStatusWithoutEchoingRawKeyAndLoadsQuizSettings() {
        apiKeyStore = FakeApiKeyStore("AIzaSyExistingSavedKey")
        quizSettingsRepository =
            FakeQuizSettingsRepository(
                QuizSettings(
                    targetBand = TargetBand.BAND_8_0,
                    quizGeneratorModelId = "custom-gen",
                    translationEvaluatorModelId = "custom-eval",
                ),
            )
        reminderSettingsRepository =
            FakeReminderSettingsRepository(
                ReminderSettings(enabled = true, hour = 8, minute = 5),
            )

        val viewModel = createViewModel()

        val state = viewModel.uiState.value
        assertTrue(state.hasSavedApiKey)
        assertEquals("", state.apiKeyInput)
        assertEquals(TargetBand.BAND_8_0, state.targetBand)
        assertEquals("custom-gen", state.quizGeneratorModelId)
        assertEquals("custom-eval", state.translationEvaluatorModelId)
        assertTrue(state.reminderEnabled)
        assertEquals(8, state.reminderHour)
        assertEquals(5, state.reminderMinute)
        assertEquals("08:05", state.reminderTimeFormatted)
    }

    @Test
    fun savesTargetBandImmediatelyWithoutOverwritingUnsavedModelInput() {
        val viewModel = createViewModel()
        viewModel.onModelAction(ModelAction.GeneratorIdChanged("unsaved-invalid model/"))

        viewModel.onTargetBandSelected(TargetBand.BAND_6_5)

        val state = viewModel.uiState.value
        assertEquals(TargetBand.BAND_6_5, state.targetBand)
        assertEquals(TargetBand.BAND_6_5, quizSettingsRepository.getQuizSettings().targetBand)
        assertEquals(
            QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
            quizSettingsRepository.getQuizSettings().quizGeneratorModelId,
        )
        assertEquals("unsaved-invalid model/", state.quizGeneratorModelId)
        assertEquals(FeedbackTone.SUCCESS, state.targetBandFeedback?.tone)
    }

    @Test
    fun loweringTargetBandClampsAdaptiveLevelsRaisingPreservesAndResetRestoresTarget() =
        runTest {
            categoryDifficultyRepository.upsertAll(
                listOf(
                    CategoryDifficulty(
                        QuestionCategory.VOCABULARY,
                        AdaptiveBand.BAND_5_5,
                        consecutiveHighScoreCount = 1,
                    ),
                    CategoryDifficulty(QuestionCategory.GRAMMAR, AdaptiveBand.BAND_8_0, consecutiveHighScoreCount = 1),
                    CategoryDifficulty(QuestionCategory.PARAPHRASING, AdaptiveBand.BAND_7_0),
                    CategoryDifficulty(QuestionCategory.READING, AdaptiveBand.BAND_7_5),
                ),
            )
            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onTargetBandSelected(TargetBand.BAND_6_5)
            advanceUntilIdle()

            val afterLower = categoryDifficultyRepository.getAll().associateBy { it.category }
            assertEquals(AdaptiveBand.BAND_5_5, afterLower[QuestionCategory.VOCABULARY]?.currentBand)
            assertEquals(AdaptiveBand.BAND_6_5, afterLower[QuestionCategory.GRAMMAR]?.currentBand)
            assertEquals(AdaptiveBand.BAND_6_5, afterLower[QuestionCategory.PARAPHRASING]?.currentBand)
            assertEquals(AdaptiveBand.BAND_6_5, afterLower[QuestionCategory.READING]?.currentBand)
            assertEquals(
                AdaptiveBand.BAND_5_5,
                viewModel.uiState.value.categoryDifficultySnapshot
                    ?.bandFor(QuestionCategory.VOCABULARY),
            )

            viewModel.onTargetBandSelected(TargetBand.BAND_8_0)
            advanceUntilIdle()

            val afterRaise = categoryDifficultyRepository.getAll().associateBy { it.category }
            assertEquals(AdaptiveBand.BAND_5_5, afterRaise[QuestionCategory.VOCABULARY]?.currentBand)
            assertEquals(AdaptiveBand.BAND_6_5, afterRaise[QuestionCategory.GRAMMAR]?.currentBand)

            viewModel.onResetAdaptiveDifficulties()
            advanceUntilIdle()

            assertTrue(categoryDifficultyRepository.getAll().all { it.currentBand == AdaptiveBand.BAND_8_0 })
            assertEquals(
                FeedbackTone.SUCCESS,
                viewModel.uiState.value.targetBandFeedback
                    ?.tone,
            )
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
    fun savesValidModelOverridesRejectsInvalidAndResetsDefaultsPreservingTargetBand() {
        val viewModel = createViewModel()
        viewModel.onTargetBandSelected(TargetBand.BAND_8_0)

        viewModel.onModelAction(ModelAction.GeneratorIdChanged("  "))
        viewModel.onModelAction(ModelAction.Save)
        assertEquals(
            FeedbackTone.ERROR,
            viewModel.uiState.value.modelFeedback
                ?.tone,
        )
        assertEquals(
            QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
            quizSettingsRepository.getQuizSettings().quizGeneratorModelId,
        )

        viewModel.onModelAction(ModelAction.GeneratorIdChanged("  gemini-alt-flash  "))
        viewModel.onModelAction(ModelAction.EvaluatorIdChanged("  gemini-alt-lite  "))
        viewModel.onModelAction(ModelAction.Save)
        assertEquals("gemini-alt-flash", viewModel.uiState.value.quizGeneratorModelId)
        assertEquals("gemini-alt-lite", viewModel.uiState.value.translationEvaluatorModelId)
        assertEquals(
            FeedbackTone.SUCCESS,
            viewModel.uiState.value.modelFeedback
                ?.tone,
        )
        assertEquals(TargetBand.BAND_8_0, quizSettingsRepository.getQuizSettings().targetBand)

        viewModel.onModelAction(ModelAction.ResetDefaults)
        assertEquals(QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID, viewModel.uiState.value.quizGeneratorModelId)
        assertEquals(
            QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
            viewModel.uiState.value.translationEvaluatorModelId,
        )
        assertEquals(TargetBand.BAND_8_0, quizSettingsRepository.getQuizSettings().targetBand)
    }

    @Test
    fun testConnectionVerifiesBothQuizModelsAndReportsSuccessWithoutLeakingKey() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSyLiveKey")
            val viewModel = createViewModel()

            viewModel.onTestConnection()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID to "AIzaSyLiveKey",
                    QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID to "AIzaSyLiveKey",
                ),
                quizAiClient.calls,
            )
            val feedback = viewModel.uiState.value.connectionTestFeedback
            assertEquals(FeedbackTone.SUCCESS, feedback?.tone)
            assertTrue(feedback!!.message.contains(QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID))
            assertTrue(feedback.message.contains(QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID))
            assertFalse(feedback.message.contains("AIzaSyLiveKey"))
        }

    @Test
    fun testConnectionPrefersUnsavedTypedKeyAndRedactsItOnFailure() =
        runTest {
            quizAiClient.nextResult = QuizAiResult.Failure(QuizAiError.InvalidApiKey)
            val viewModel = createViewModel()

            viewModel.onApiKeyAction(ApiKeyAction.InputChanged("AIzaSyTypedUnsavedKey"))
            viewModel.onTestConnection()
            advanceUntilIdle()

            assertEquals(
                listOf(QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID to "AIzaSyTypedUnsavedKey"),
                quizAiClient.calls,
            )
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

            assertTrue(quizAiClient.calls.isEmpty())
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.connectionTestFeedback
                    ?.tone,
            )
        }

    @Test
    fun testConnectionReportsEvaluatorModelFailureClearly() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSyLiveKey")
            quizAiClient.resultsByModel[QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID] =
                QuizAiResult.Failure(QuizAiError.InvalidModel(QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID))
            val viewModel = createViewModel()

            viewModel.onTestConnection()
            advanceUntilIdle()

            val feedback = viewModel.uiState.value.connectionTestFeedback
            assertEquals(FeedbackTone.ERROR, feedback?.tone)
            assertTrue(feedback!!.message.contains("Evaluator", ignoreCase = true))
            assertTrue(feedback.message.contains(QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID))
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

        viewModel.onReminderAction(ReminderAction.EnabledChanged(false))
        assertFalse(viewModel.uiState.value.reminderEnabled)
        assertEquals(1, reminderScheduler.cancelCount)
    }

    @Test
    fun updatingReminderTimeSavesAndValidatesRange() {
        val viewModel = createViewModel()

        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 25, minute = 0))
        assertEquals(
            FeedbackTone.ERROR,
            viewModel.uiState.value.reminderFeedback
                ?.tone,
        )
        assertEquals(ReminderSettings(), reminderSettingsRepository.getReminderSettings())

        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 19, minute = 45))
        assertEquals("19:45", viewModel.uiState.value.reminderTimeFormatted)
        assertTrue(reminderScheduler.scheduledNext.isEmpty())

        viewModel.onReminderAction(ReminderAction.EnabledChanged(true))
        viewModel.onReminderAction(ReminderAction.TimeChanged(hour = 20, minute = 15))
        assertEquals(
            ReminderSettings(enabled = true, hour = 20, minute = 15),
            reminderScheduler.scheduledNext.last(),
        )
    }

    @Test
    fun exportBackupWritesSecretFreeV3JsonAndReportsSummaryCounts() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSySuperSecretSentinel")
            val doc = LocalBackupValidatorTest.validDocument()
            backupStore.snapshot =
                BackupDatabaseSnapshot(
                    dailyQuizzes = doc.dailyQuizzes,
                    vocabularyEntries = doc.vocabularyEntries,
                    categoryDifficulties = doc.categoryDifficulties,
                )
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isBackupBusy)
            assertEquals(FeedbackTone.SUCCESS, state.backupFeedback?.tone)
            val message = state.backupFeedback?.message.orEmpty()
            assertTrue("Expected daily quiz count in '$message'", message.contains("2 daily quizzes"))
            assertTrue("Expected completed quiz count in '$message'", message.contains("1 completed"))
            assertTrue("Expected vocabulary count in '$message'", message.contains("2 vocabulary entries"))
            val written = documentIo.written["content://backup.json"]
            assertNotNull(written)
            assertFalse(written!!.contains("AIzaSySuperSecretSentinel"))
            assertFalse(written.contains("apiKey", ignoreCase = true))
            assertTrue(written.contains("\"schemaVersion\": 3"))
            assertEquals("dailydraft-backup-2026-12-29.json", viewModel.suggestedBackupFileName())
        }

    @Test
    fun restorePreviewCancelAndConfirmPreserveApiKeyAndSyncQuizSettings() =
        runTest {
            apiKeyStore = FakeApiKeyStore("AIzaSyKeepMyKey")
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    quizSettings =
                        BackupQuizSettings(
                            targetBand = TargetBand.BAND_8_0.name,
                            quizGeneratorModelId = "restored-gen",
                            translationEvaluatorModelId = "restored-eval",
                        ),
                    reminderSettings = BackupReminderSettings(enabled = true, hour = 18, minute = 45),
                )
            documentIo.readable["content://valid.json"] = LocalBackupValidator.encode(doc)
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://valid.json"))
            advanceUntilIdle()

            val preview = viewModel.uiState.value.pendingRestorePreview
            assertNotNull(preview)
            assertEquals(2, preview!!.summary.dailyQuizCount)
            assertEquals(1, preview.summary.completedQuizCount)
            assertEquals(2, preview.summary.vocabularyEntryCount)
            assertEquals(0, backupStore.replaceCalls)

            viewModel.onBackupAction(BackupAction.DismissRestorePreview)
            assertNull(viewModel.uiState.value.pendingRestorePreview)
            assertEquals(0, backupStore.replaceCalls)
            assertEquals("AIzaSyKeepMyKey", apiKeyStore.getApiKey())

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://valid.json"))
            advanceUntilIdle()
            viewModel.onBackupAction(BackupAction.ConfirmRestore)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.pendingRestorePreview)
            assertEquals(1, backupStore.replaceCalls)
            assertEquals(TargetBand.BAND_8_0, state.targetBand)
            assertEquals("restored-gen", state.quizGeneratorModelId)
            assertEquals("restored-eval", state.translationEvaluatorModelId)
            assertTrue(state.reminderEnabled)
            assertEquals("18:45", state.reminderTimeFormatted)
            assertTrue(state.hasSavedApiKey)
            assertEquals("AIzaSyKeepMyKey", apiKeyStore.getApiKey())
            assertEquals(FeedbackTone.SUCCESS, state.backupFeedback?.tone)
            assertTrue(
                state.backupFeedback
                    ?.message
                    .orEmpty()
                    .contains("2 vocabulary entries"),
            )
            assertEquals(
                listOf(ReminderSettings(enabled = true, hour = 18, minute = 45)),
                reminderScheduler.scheduledNext,
            )
        }

    @Test
    fun restoringV2BackupReportsZeroVocabularyEntries() =
        runTest {
            val v2Doc =
                LocalBackupValidatorTest.validDocument().copy(
                    schemaVersion = LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION,
                    vocabularyEntries = emptyList(),
                    categoryDifficulties = emptyList(),
                )
            documentIo.readable["content://v2.json"] = LocalBackupValidator.encode(v2Doc)
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.SelectFileForRestore("content://v2.json"))
            advanceUntilIdle()
            assertEquals(
                0,
                viewModel.uiState.value.pendingRestorePreview
                    ?.summary
                    ?.vocabularyEntryCount,
            )

            viewModel.onBackupAction(BackupAction.ConfirmRestore)
            advanceUntilIdle()

            val message =
                viewModel.uiState.value.backupFeedback
                    ?.message
                    .orEmpty()
            assertEquals(
                FeedbackTone.SUCCESS,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )
            assertTrue("Expected zero vocabulary count in '$message'", message.contains("0 vocabulary entries"))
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
            quizSettingsRepository =
                FakeQuizSettingsRepository(
                    QuizSettings(TargetBand.BAND_6_5, "old-gen", "old-eval"),
                )
            reminderSettingsRepository =
                FakeReminderSettingsRepository(
                    ReminderSettings(enabled = false, hour = 21, minute = 0),
                ).apply {
                    saveFailure = IllegalStateException("Failed to persist reminder settings.")
                }
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    quizSettings =
                        BackupQuizSettings(
                            targetBand = TargetBand.BAND_8_0.name,
                            quizGeneratorModelId = "restored-gen",
                            translationEvaluatorModelId = "restored-eval",
                        ),
                    reminderSettings = BackupReminderSettings(enabled = true, hour = 7, minute = 30),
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
            assertEquals(TargetBand.BAND_8_0, state.targetBand)
            assertEquals("restored-gen", state.quizGeneratorModelId)
            assertEquals("restored-eval", state.translationEvaluatorModelId)
            assertFalse(state.reminderEnabled)
            assertEquals(21, state.reminderHour)
            assertEquals(0, state.reminderMinute)
        }

    @Test
    fun unexpectedBackupExceptionsEmitNonSecretDegradedEventsAndCancellationIsIgnored() =
        runTest {
            backupStore.readSnapshotFailure = IllegalStateException("AIzaSyLeakSentinel")
            val viewModel = createViewModel()

            viewModel.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isBackupBusy)
            assertEquals(
                FeedbackTone.ERROR,
                viewModel.uiState.value.backupFeedback
                    ?.tone,
            )
            assertEquals(
                listOf(
                    "status=\"DEGRADED\" event=\"backup_export_json_failed\" cause=\"IllegalStateException\"",
                ),
                degradedEventLogger.eventsFor("SettingsViewModel"),
            )
            assertTrue(degradedEventLogger.events.none { it.second.contains("AIzaSyLeakSentinel") })

            degradedEventLogger.events.clear()
            backupStore.readSnapshotFailure = CancellationException("cancelled")
            val cancelVm = createViewModel()
            cancelVm.onBackupAction(BackupAction.ExportJson("content://backup.json"))
            advanceUntilIdle()

            assertNull(cancelVm.uiState.value.backupFeedback)
            assertTrue(degradedEventLogger.eventsFor("SettingsViewModel").isEmpty())
        }

    private class FakeBackupStore : LocalBackupStore {
        var snapshot = BackupDatabaseSnapshot(emptyList())
        var replaceCalls = 0
        var readSnapshotFailure: Throwable? = null

        override suspend fun readSnapshot(): BackupDatabaseSnapshot {
            readSnapshotFailure?.let { throw it }
            return snapshot
        }

        override suspend fun replaceAll(document: LocalBackupDocument) {
            replaceCalls++
            snapshot =
                BackupDatabaseSnapshot(
                    dailyQuizzes = document.dailyQuizzes,
                    vocabularyEntries = document.vocabularyEntries,
                    categoryDifficulties = document.categoryDifficulties,
                )
        }
    }

    private class FakeBackupDocumentIo : BackupDocumentIo {
        val written = mutableMapOf<String, String>()
        val readable = mutableMapOf<String, String>()
        var writeFailure: Throwable? = null

        override suspend fun writeText(
            uriString: String,
            content: String,
        ): Result<Unit> {
            writeFailure?.let { return Result.failure(it) }
            written[uriString] = content
            return Result.success(Unit)
        }

        override suspend fun readText(uriString: String): Result<String> {
            val text = readable[uriString] ?: return Result.failure(IOException("Missing file"))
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

        fun eventsFor(tag: String): List<String> = events.filter { it.first == tag }.map { it.second }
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

    private class FakeQuizSettingsRepository(
        initial: QuizSettings,
    ) : QuizSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeQuizSettings(): Flow<QuizSettings> = flow

        override fun getQuizSettings(): QuizSettings = flow.value

        override fun saveQuizSettings(settings: QuizSettings) {
            val gen = settings.quizGeneratorModelId.trim()
            val eval = settings.translationEvaluatorModelId.trim()
            require(QuizSettings.isValidModelId(gen)) { "Invalid generator model ID." }
            require(QuizSettings.isValidModelId(eval)) { "Invalid evaluator model ID." }
            flow.value = settings.copy(quizGeneratorModelId = gen, translationEvaluatorModelId = eval)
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
            flow.value = settings
        }
    }

    private class RecordingReminderScheduler : DailyReminderScheduler {
        val scheduledNext = mutableListOf<ReminderSettings>()
        var cancelCount = 0

        override fun scheduleNext(settings: ReminderSettings) {
            scheduledNext.add(settings)
        }

        override fun scheduleTomorrow(settings: ReminderSettings) = Unit

        override fun cancel() {
            cancelCount++
        }
    }

    private class FakeQuizAiClient : QuizAiClient {
        val calls = mutableListOf<Pair<String, String>>()
        val resultsByModel = mutableMapOf<String, QuizAiResult<Unit>>()
        var nextResult: QuizAiResult<Unit> = QuizAiResult.Success(Unit)

        override suspend fun generateDailyQuiz(
            context: QuizGenerationContext,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> = throw NotImplementedError()

        override suspend fun evaluateTranslation(
            chinesePrompt: String,
            userTranslation: String,
            referenceTranslations: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<TranslationEvaluationResult> = throw NotImplementedError()

        override suspend fun lookupVocabularyWords(
            words: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<List<VocabularyLookupItem>> = throw NotImplementedError()

        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): QuizAiResult<Unit> {
            calls.add(modelId to apiKey)
            return resultsByModel[modelId] ?: nextResult
        }
    }

    private class FakeDailyQuizRepository : DailyQuizRepository {
        private val state = MutableStateFlow<Map<String, DailyQuiz>>(emptyMap())

        override fun observeAll(): Flow<List<DailyQuiz>> =
            state.map { map -> map.values.sortedByDescending { it.dateKey } }

        override fun observeByDate(dateKey: String): Flow<DailyQuiz?> = state.map { it[dateKey] }

        override suspend fun getAll(): List<DailyQuiz> = state.value.values.sortedByDescending { it.dateKey }

        override suspend fun getByDate(dateKey: String): DailyQuiz? = state.value[dateKey]

        override suspend fun upsert(quiz: DailyQuiz) {
            state.value = state.value + (quiz.dateKey to quiz)
        }

        override suspend fun deleteByDate(dateKey: String) {
            state.value = state.value - dateKey
        }
    }

    private class FakeCategoryDifficultyRepository : CategoryDifficultyRepository {
        private val state = MutableStateFlow<Map<QuestionCategory, CategoryDifficulty>>(emptyMap())

        override fun observeAll(): Flow<List<CategoryDifficulty>> =
            state.map { map -> map.values.sortedBy { it.category.ordinal } }

        override suspend fun getAll(): List<CategoryDifficulty> = state.value.values.sortedBy { it.category.ordinal }

        override suspend fun upsertAll(difficulties: List<CategoryDifficulty>) {
            state.value = state.value + difficulties.associateBy { it.category }
        }

        override suspend fun deleteAll() {
            state.value = emptyMap()
        }
    }
}
