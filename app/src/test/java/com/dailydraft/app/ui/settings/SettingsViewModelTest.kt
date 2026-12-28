package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.ReviewAiClient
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

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var modelSettingsRepository: FakeModelSettingsRepository
    private lateinit var aiClient: FakeReviewAiClient
    private lateinit var reminderSettingsRepository: FakeReminderSettingsRepository
    private lateinit var reminderScheduler: RecordingReminderScheduler

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        apiKeyStore = FakeApiKeyStore(initialKey = null)
        modelSettingsRepository = FakeModelSettingsRepository(ReviewSettings())
        aiClient = FakeReviewAiClient()
        reminderSettingsRepository = FakeReminderSettingsRepository(ReminderSettings())
        reminderScheduler = RecordingReminderScheduler()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = SettingsViewModel(
        apiKeyStore = apiKeyStore,
        modelSettingsRepository = modelSettingsRepository,
        reviewAiClient = aiClient,
        reminderSettingsRepository = reminderSettingsRepository,
        dailyReminderScheduler = reminderScheduler,
    )

    @Test
    fun loadsSavedKeyStatusWithoutEchoingRawKeyAndLoadsModelIds() {
        apiKeyStore = FakeApiKeyStore("AIzaSyExistingSavedKey")
        modelSettingsRepository = FakeModelSettingsRepository(
            ReviewSettings(standardModelId = "custom-std", deeperModelId = "custom-deep"),
        )
        reminderSettingsRepository = FakeReminderSettingsRepository(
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

        viewModel.onApiKeyInputChanged("  AIzaSyNewKey123  ")
        viewModel.onSaveApiKey()

        val state = viewModel.uiState.value
        assertTrue(state.hasSavedApiKey)
        assertEquals("", state.apiKeyInput)
        assertEquals("AIzaSyNewKey123", apiKeyStore.getApiKey())
        assertEquals(FeedbackTone.SUCCESS, state.apiKeyFeedback?.tone)
        assertFalse(state.apiKeyFeedback?.message.orEmpty().contains("AIzaSyNewKey123"))
    }

    @Test
    fun rejectsBlankOrWhitespaceApiKeyWithErrorFeedback() {
        val viewModel = createViewModel()

        viewModel.onApiKeyInputChanged("   \t ")
        viewModel.onSaveApiKey()

        val state = viewModel.uiState.value
        assertFalse(state.hasSavedApiKey)
        assertNull(apiKeyStore.getApiKey())
        assertEquals(FeedbackTone.ERROR, state.apiKeyFeedback?.tone)
    }

    @Test
    fun clearApiKeyRemovesStoredKeyAndResetsConnectionFeedback() = runTest {
        apiKeyStore = FakeApiKeyStore("AIzaSySavedKey")
        val viewModel = createViewModel()

        viewModel.onTestConnection()
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.connectionTestFeedback)

        viewModel.onClearApiKey()

        val state = viewModel.uiState.value
        assertFalse(state.hasSavedApiKey)
        assertNull(apiKeyStore.getApiKey())
        assertNull(state.connectionTestFeedback)
        assertEquals(FeedbackTone.SUCCESS, state.apiKeyFeedback?.tone)
    }

    @Test
    fun savesValidModelOverridesRejectsBlankAndResetsDefaults() {
        val viewModel = createViewModel()

        viewModel.onStandardModelIdChanged("  ")
        viewModel.onSaveModels()
        assertEquals(FeedbackTone.ERROR, viewModel.uiState.value.modelFeedback?.tone)
        assertEquals(ReviewSettings(), modelSettingsRepository.getSettings())

        viewModel.onStandardModelIdChanged("  gemini-alt-lite  ")
        viewModel.onDeeperModelIdChanged("  gemini-alt-flash  ")
        viewModel.onSaveModels()
        assertEquals("gemini-alt-lite", viewModel.uiState.value.standardModelId)
        assertEquals("gemini-alt-flash", viewModel.uiState.value.deeperModelId)
        assertEquals(FeedbackTone.SUCCESS, viewModel.uiState.value.modelFeedback?.tone)

        viewModel.onResetModelsToDefaults()
        assertEquals("gemini-3.5-flash-lite", viewModel.uiState.value.standardModelId)
        assertEquals("gemini-3-flash-preview", viewModel.uiState.value.deeperModelId)
        assertEquals(ReviewSettings(), modelSettingsRepository.getSettings())
    }

    @Test
    fun testConnectionVerifiesBothConfiguredModelsAndReportsLatencies() = runTest {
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
    fun testConnectionPrefersUnsavedTypedKeyAndNeverLeaksItOnFailure() = runTest {
        aiClient.nextResult = ConnectionTestResult.Failure(ReviewAiError.InvalidApiKey)
        val viewModel = createViewModel()

        viewModel.onApiKeyInputChanged("AIzaSyTypedUnsavedKey")
        viewModel.onTestConnection()
        advanceUntilIdle()

        assertEquals(listOf("AIzaSyTypedUnsavedKey" to "gemini-3.5-flash-lite"), aiClient.calls)
        val feedback = viewModel.uiState.value.connectionTestFeedback
        assertEquals(FeedbackTone.ERROR, feedback?.tone)
        assertFalse(feedback!!.message.contains("AIzaSyTypedUnsavedKey"))
    }

    @Test
    fun testConnectionWithoutAnyKeyReportsErrorWithoutCallingClient() = runTest {
        val viewModel = createViewModel()

        viewModel.onTestConnection()
        advanceUntilIdle()

        assertTrue(aiClient.calls.isEmpty())
        assertEquals(FeedbackTone.ERROR, viewModel.uiState.value.connectionTestFeedback?.tone)
    }

    @Test
    fun testConnectionChecksDeeperModelFailureClearly() = runTest {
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

        viewModel.onReminderEnabledChanged(true)
        assertTrue(viewModel.uiState.value.reminderEnabled)
        assertFalse(viewModel.uiState.value.showReminderPermissionWarning)
        assertEquals(ReminderSettings(enabled = true, hour = 21, minute = 0), reminderSettingsRepository.getReminderSettings())
        assertEquals(listOf(ReminderSettings(enabled = true, hour = 21, minute = 0)), reminderScheduler.scheduledNext)
        assertEquals(FeedbackTone.SUCCESS, viewModel.uiState.value.reminderFeedback?.tone)

        viewModel.onReminderEnabledChanged(false)
        assertFalse(viewModel.uiState.value.reminderEnabled)
        assertEquals(ReminderSettings(enabled = false, hour = 21, minute = 0), reminderSettingsRepository.getReminderSettings())
        assertEquals(1, reminderScheduler.cancelCount)
    }

    @Test
    fun updatingReminderTimeSavesAndReschedulesOnlyWhenEnabled() {
        val viewModel = createViewModel()

        viewModel.onReminderTimeChanged(hour = 19, minute = 45)
        assertEquals(19, viewModel.uiState.value.reminderHour)
        assertEquals(45, viewModel.uiState.value.reminderMinute)
        assertEquals("19:45", viewModel.uiState.value.reminderTimeFormatted)
        assertEquals(ReminderSettings(enabled = false, hour = 19, minute = 45), reminderSettingsRepository.getReminderSettings())
        assertTrue(reminderScheduler.scheduledNext.isEmpty())

        viewModel.onReminderEnabledChanged(true)
        viewModel.onReminderTimeChanged(hour = 20, minute = 15)
        assertEquals("20:15", viewModel.uiState.value.reminderTimeFormatted)
        assertEquals(
            ReminderSettings(enabled = true, hour = 20, minute = 15),
            reminderScheduler.scheduledNext.last(),
        )
    }

    @Test
    fun updatingReminderTimeRejectsOutOfRangeValues() {
        val viewModel = createViewModel()

        viewModel.onReminderTimeChanged(hour = 25, minute = 0)
        assertEquals(FeedbackTone.ERROR, viewModel.uiState.value.reminderFeedback?.tone)
        assertEquals(ReminderSettings(), reminderSettingsRepository.getReminderSettings())
        assertTrue(reminderScheduler.scheduledNext.isEmpty())

        viewModel.onReminderTimeChanged(hour = 21, minute = 60)
        assertEquals(FeedbackTone.ERROR, viewModel.uiState.value.reminderFeedback?.tone)
        assertEquals(ReminderSettings(), reminderSettingsRepository.getReminderSettings())
    }

    @Test
    fun notificationPermissionDeniedKeepsReminderDisabledAndShowsWarning() {
        reminderSettingsRepository = FakeReminderSettingsRepository(
            ReminderSettings(enabled = true, hour = 21, minute = 0),
        )
        val viewModel = createViewModel()

        viewModel.onReminderPermissionDenied()

        val state = viewModel.uiState.value
        assertFalse(state.reminderEnabled)
        assertTrue(state.showReminderPermissionWarning)
        assertFalse(reminderSettingsRepository.getReminderSettings().enabled)
        assertEquals(1, reminderScheduler.cancelCount)

        viewModel.onNotificationPermissionStatusChanged(isGranted = true)
        assertFalse(viewModel.uiState.value.showReminderPermissionWarning)
    }

    private class FakeApiKeyStore(initialKey: String?) : ApiKeyStore {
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

    private class FakeModelSettingsRepository(initial: ReviewSettings) : ModelSettingsRepository {
        private val flow = MutableStateFlow(initial)
        override fun observeSettings(): Flow<ReviewSettings> = flow
        override fun getSettings(): ReviewSettings = flow.value
        override fun saveSettings(standardModelId: String, deeperModelId: String): Result<ReviewSettings> {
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

    private class FakeReminderSettingsRepository(initial: ReminderSettings) : ReminderSettingsRepository {
        private val flow = MutableStateFlow(initial)
        override fun observeReminderSettings(): Flow<ReminderSettings> = flow
        override fun getReminderSettings(): ReminderSettings = flow.value
        override fun saveReminderSettings(settings: ReminderSettings) {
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

        override fun scheduleNext(settings: ReminderSettings) {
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

        override suspend fun reviewEntry(textSnapshot: String, depth: ReviewDepth): ReviewAiResult =
            ReviewAiResult.Failure(ReviewAiError.UnknownError(detail = "Unused"))

        override suspend fun testConnection(apiKey: String, modelId: String): ConnectionTestResult {
            calls.add(apiKey to modelId)
            return resultsByModel[modelId]
                ?: nextResult
                ?: ConnectionTestResult.Success(modelId = modelId, latencyMs = 123L)
        }
    }
}
