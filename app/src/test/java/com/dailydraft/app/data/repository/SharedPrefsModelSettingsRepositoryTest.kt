package com.dailydraft.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SharedPrefsModelSettingsRepositoryTest {
    private lateinit var prefs: SharedPreferences
    private lateinit var repository: SharedPrefsModelSettingsRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(SharedPrefsModelSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        repository = SharedPrefsModelSettingsRepository(prefs)
    }

    @Test
    fun returnsDefaultGemini3ModelsWhenUnconfigured() =
        runTest {
            val settings = repository.getSettings()
            assertEquals("gemini-3.5-flash-lite", settings.standardModelId)
            assertEquals("gemini-3-flash-preview", settings.deeperModelId)
            assertEquals("gemini-3.5-flash-lite", settings.modelIdFor(ReviewDepth.STANDARD))
            assertEquals("gemini-3-flash-preview", settings.modelIdFor(ReviewDepth.DEEPER))
            assertEquals(settings, repository.observeSettings().first())
        }

    @Test
    fun savesTrimmedOverridesAndPersistsAcrossInstances() =
        runTest {
            val result =
                repository.saveSettings(
                    standardModelId = "  gemini-custom-standard  ",
                    deeperModelId = "  gemini-custom-deeper  ",
                )

            assertTrue(result.isSuccess)
            val reloaded = SharedPrefsModelSettingsRepository(prefs).getSettings()
            assertEquals("gemini-custom-standard", reloaded.standardModelId)
            assertEquals("gemini-custom-deeper", reloaded.deeperModelId)
            assertEquals(reloaded, repository.observeSettings().first())
        }

    @Test
    fun rejectsBlankOrMalformedModelIds() {
        assertTrue(repository.saveSettings("", "gemini-3-flash-preview").isFailure)
        assertTrue(repository.saveSettings("   ", "gemini-3-flash-preview").isFailure)
        assertTrue(repository.saveSettings("gemini-3.5-flash-lite", "   ").isFailure)
        assertTrue(repository.saveSettings("bad model", "gemini-3-flash-preview").isFailure)
        assertTrue(repository.saveSettings("bad/model", "gemini-3-flash-preview").isFailure)
        assertTrue(repository.saveSettings("gemini-3.5-flash-lite", "bad?key=1").isFailure)
        assertEquals(ReviewSettings(), repository.getSettings())
    }

    @Test
    fun resetToDefaultsRestoresDefaultModelIds() =
        runTest {
            assertTrue(repository.saveSettings("custom-a", "custom-b").isSuccess)

            val reset = repository.resetToDefaults()
            assertEquals(ReviewSettings(), reset)
            assertEquals(ReviewSettings(), repository.getSettings())
            assertEquals(ReviewSettings(), repository.observeSettings().first())
        }
}
