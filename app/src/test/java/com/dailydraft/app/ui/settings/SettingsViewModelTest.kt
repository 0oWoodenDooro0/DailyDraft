package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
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

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        apiKeyStore = FakeApiKeyStore(initialKey = null)
        modelSettingsRepository = FakeModelSettingsRepository(ReviewSettings())
        aiClient = FakeReviewAiClient()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsSavedKeyStatusWithoutEchoingRawKeyAndLoadsModelIds() {
        apiKeyStore = FakeApiKeyStore("AIzaSyExistingSavedKey")
        modelSettingsRepository = FakeModelSettingsRepository(
            ReviewSettings(standardModelId = "custom-std", deeperModelId = "custom-deep"),
        )

        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

        val state = viewModel.uiState.value
        assertTrue(state.hasSavedApiKey)
        assertEquals("", state.apiKeyInput)
        assertEquals("custom-std", state.standardModelId)
        assertEquals("custom-deep", state.deeperModelId)
    }

    @Test
    fun savesApiKeyClearsInputFieldAndUpdatesStatus() {
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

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
        val viewModel = SettingsViewModel(apiKeyStore, modelSettingsRepository, aiClient)

        viewModel.onTestConnection()
        advanceUntilIdle()

        val feedback = viewModel.uiState.value.connectionTestFeedback
        assertEquals(FeedbackTone.ERROR, feedback?.tone)
        assertTrue(feedback!!.message.contains("Deeper"))
        assertTrue(feedback.message.contains("gemini-3-flash-preview"))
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
