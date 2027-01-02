package com.dailydraft.app.domain.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.backup.RoomLocalBackupStore
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.repository.EncryptedApiKeyStore
import com.dailydraft.app.data.security.AesGcmCipher
import com.dailydraft.app.data.security.EncryptedPayload
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Property-based verification for Local Backup v2 (ADR-0004 & ADR-0005).
 */
@RunWith(RobolectricTestRunner::class)
class LocalBackupPropertyTest {
    private lateinit var context: Context
    private lateinit var database: DailyDraftDatabase
    private lateinit var store: RoomLocalBackupStore
    private lateinit var apiKeyStore: EncryptedApiKeyStore

    private val zoneId: ZoneId = ZoneId.of("Asia/Taipei")
    private val fixedClock: Clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"), zoneId)
    private val json = Json { encodeDefaults = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        val transactionRunner =
            object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction(block)
            }
        store =
            RoomLocalBackupStore(
                dailyQuizDao = database.dailyQuizDao(),
                transactionRunner = transactionRunner,
                degradedEventLogger = DegradedEventLogger { _, _ -> },
            )
        val prefs = context.getSharedPreferences("prop_test_secure_prefs_v2", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        apiKeyStore =
            EncryptedApiKeyStore(
                preferences = prefs,
                cipher = ReverseFakeCipher(),
                degradedEventLogger = DegradedEventLogger { _, _ -> },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun randomizedV2DatasetsRoundTripExcludeSecretAndRejectMutationsWithoutDbChange() =
        runTest {
            val random = Random(SEED)
            val sentinelSecret = "AIzaSySENTINEL_BACKUP_V2_SECRET_987654321"
            assertTrue(apiKeyStore.saveApiKey(sentinelSecret).isSuccess)

            var mutationsRejected = 0
            var emptyDatasets = 0

            for (trial in 1..TRIAL_COUNT) {
                val doc = generateValidDocument(random, trial)
                if (doc.dailyQuizzes.isEmpty()) emptyDatasets++

                val quizSettingsRepo =
                    FakeQuizSettingsRepository(
                        QuizSettings(
                            targetBand = TargetBand.valueOf(doc.quizSettings.targetBand),
                            quizGeneratorModelId = doc.quizSettings.quizGeneratorModelId,
                            translationEvaluatorModelId = doc.quizSettings.translationEvaluatorModelId,
                        ),
                    )
                val reminderRepo =
                    FakeReminderSettingsRepository(
                        ReminderSettings(
                            enabled = doc.reminderSettings.enabled,
                            hour = doc.reminderSettings.hour,
                            minute = doc.reminderSettings.minute,
                        ),
                    )
                val scheduler = RecordingScheduler()
                val coordinator =
                    LocalBackupCoordinator(
                        localBackupStore = store,
                        quizSettingsRepository = quizSettingsRepo,
                        reminderSettingsRepository = reminderRepo,
                        dailyReminderScheduler = scheduler,
                        degradedEventLogger = DegradedEventLogger { _, _ -> },
                        clock = fixedClock,
                        zoneId = zoneId,
                    )

                store.replaceAll(doc)

                val exportedJson = coordinator.exportBackupJson()
                assertFalse(
                    "Trial $trial: backup JSON leaked sentinel API key!",
                    exportedJson.contains(sentinelSecret),
                )
                assertFalse(
                    "Trial $trial: backup JSON contains unexpected 'apiKey' field!",
                    exportedJson.contains("apiKey", ignoreCase = true),
                )
                assertEquals(sentinelSecret, apiKeyStore.getApiKey())

                val parseResult = coordinator.prepareRestore(exportedJson)
                assertTrue(
                    "Trial $trial: valid export failed validation: $parseResult",
                    parseResult is BackupParseResult.Valid,
                )
                val parsed = parseResult as BackupParseResult.Valid
                assertEquals(doc.dailyQuizzes.size, parsed.summary.dailyQuizCount)
                assertEquals(doc.dailyQuizzes.count { it.completedAt != null }, parsed.summary.completedQuizCount)

                // Wipe DB and mutate settings before restoring
                store.replaceAll(sentinelWipeDocument(trial))
                quizSettingsRepo.saveQuizSettings(QuizSettings(TargetBand.BAND_6_5, "other-gen", "other-eval"))
                reminderRepo.saveReminderSettings(ReminderSettings(!doc.reminderSettings.enabled, 0, 0))
                scheduler.reset()

                val restoreOutcome = coordinator.confirmRestore(parsed.document)
                assertTrue(
                    "Trial $trial: confirmRestore failed: $restoreOutcome",
                    restoreOutcome is RestoreOutcome.Success,
                )

                assertEquals(exportedJson, coordinator.exportBackupJson())
                assertEquals(
                    QuizSettings(
                        targetBand = TargetBand.valueOf(doc.quizSettings.targetBand),
                        quizGeneratorModelId = doc.quizSettings.quizGeneratorModelId,
                        translationEvaluatorModelId = doc.quizSettings.translationEvaluatorModelId,
                    ),
                    quizSettingsRepo.getQuizSettings(),
                )
                val expectedReminder =
                    ReminderSettings(
                        enabled = doc.reminderSettings.enabled,
                        hour = doc.reminderSettings.hour,
                        minute = doc.reminderSettings.minute,
                    )
                assertEquals(expectedReminder, reminderRepo.getReminderSettings())
                if (expectedReminder.enabled) {
                    assertEquals(listOf(expectedReminder), scheduler.scheduledNext)
                    assertEquals(0, scheduler.cancelCount)
                } else {
                    assertTrue(scheduler.scheduledNext.isEmpty())
                    assertEquals(1, scheduler.cancelCount)
                }
                assertEquals(sentinelSecret, apiKeyStore.getApiKey())

                // Verify mutations are rejected with zero DB/settings changes
                val snapshotBefore = store.readSnapshot()
                val quizSettingsBefore = quizSettingsRepo.getQuizSettings()
                val reminderBefore = reminderRepo.getReminderSettings()
                scheduler.reset()

                for (badJson in listOf(
                    exportedJson.dropLast(random.nextInt(1, 15).coerceAtMost(exportedJson.length)),
                    "$exportedJson x",
                )) {
                    assertTrue(coordinator.prepareRestore(badJson) is BackupParseResult.Invalid)
                    assertEquals(snapshotBefore, store.readSnapshot())
                    mutationsRejected++
                }

                for (badDoc in buildInvalidMutations(doc, random)) {
                    assertTrue(
                        "Trial $trial: mutated doc was accepted",
                        coordinator.confirmRestore(badDoc) is RestoreOutcome.InvalidBackup,
                    )
                    assertEquals(snapshotBefore, store.readSnapshot())
                    assertEquals(quizSettingsBefore, quizSettingsRepo.getQuizSettings())
                    assertEquals(reminderBefore, reminderRepo.getReminderSettings())
                    assertTrue(scheduler.scheduledNext.isEmpty())
                    assertEquals(0, scheduler.cancelCount)
                    mutationsRejected++
                }
            }

            assertTrue("Expected at least 1 empty dataset", emptyDatasets >= 1)
            assertTrue("Expected >300 rejected mutations, got $mutationsRejected", mutationsRejected > 300)
        }

    private fun generateValidDocument(
        random: Random,
        trial: Int,
    ): LocalBackupDocument {
        val quizCount = if (trial == 1) 0 else random.nextInt(0, 6)
        val baseDate = LocalDate.of(2026, 12, 29)
        val quizzes =
            (0 until quizCount).map { idx ->
                val dateKey = baseDate.minusDays(idx.toLong()).toString()
                val targetBand = TargetBand.entries[random.nextInt(TargetBand.entries.size)]
                val completed = random.nextBoolean()
                val selfChecked = completed && random.nextBoolean()
                val hasEval = completed && !selfChecked
                val questions =
                    (0 until 10).map { qIdx ->
                        val cat = QuestionCategory.entries[random.nextInt(QuestionCategory.entries.size)]
                        McqQuestion(
                            index = qIdx,
                            category = cat,
                            passage = if (cat == QuestionCategory.READING) "Passage $trial-$idx-$qIdx" else null,
                            stem = "Stem $trial-$idx-$qIdx with \"quotes\"?",
                            options = listOf("A $qIdx", "B $qIdx", "C $qIdx", "D $qIdx"),
                            correctOptionIndex = random.nextInt(0, 4),
                            explanationZh = "解釋 $qIdx",
                            selectedOptionIndex = if (completed || random.nextBoolean()) random.nextInt(0, 4) else null,
                        )
                    }
                val prompt =
                    TranslationPrompt(
                        chinesePrompt = "翻譯題目 $trial-$idx",
                        referenceTranslations = listOf("Reference translation $trial-$idx."),
                        keyHints = if (random.nextBoolean()) listOf("hint") else emptyList(),
                    )
                val evaluation =
                    if (hasEval) {
                        TranslationEvaluation(
                            verdict = TranslationVerdict.entries[random.nextInt(TranslationVerdict.entries.size)],
                            feedbackZh = "評語 $trial-$idx",
                            tipsZh = listOf("建議"),
                            referenceTranslations = listOf("Reference $trial-$idx."),
                            evaluatedAt = 1_735_000_000_000L + idx,
                            modelId = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
                        )
                    } else {
                        null
                    }
                val createdAt = 1_734_000_000_000L + idx * 86_400_000L
                BackupDailyQuiz(
                    dateKey = dateKey,
                    targetBand = targetBand.name,
                    questionsJson = json.encodeToString(questions),
                    translationPromptJson = json.encodeToString(prompt),
                    translationAnswer = if (completed) "My translation $idx" else "",
                    translationEvaluationJson = evaluation?.let { json.encodeToString(it) },
                    selfChecked = selfChecked,
                    generationModelId =
                        if (random.nextBoolean()) {
                            QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID
                        } else {
                            "custom-gen-$trial"
                        },
                    createdAt = createdAt,
                    completedAt = if (completed) createdAt + 600_000L else null,
                )
            }

        return LocalBackupDocument(
            schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = fixedClock.millis(),
            dailyQuizzes = quizzes,
            quizSettings =
                BackupQuizSettings(
                    targetBand = TargetBand.entries[random.nextInt(TargetBand.entries.size)].name,
                    quizGeneratorModelId =
                        if (random.nextBoolean()) {
                            QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID
                        } else {
                            "custom-gen-$trial"
                        },
                    translationEvaluatorModelId =
                        if (random.nextBoolean()) {
                            QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID
                        } else {
                            "custom-eval-$trial"
                        },
                ),
            reminderSettings =
                BackupReminderSettings(
                    enabled = random.nextBoolean(),
                    hour = random.nextInt(0, 24),
                    minute = random.nextInt(0, 60),
                ),
        )
    }

    private fun buildInvalidMutations(
        doc: LocalBackupDocument,
        random: Random,
    ): List<LocalBackupDocument> {
        val mutations = mutableListOf<LocalBackupDocument>()
        mutations.add(doc.copy(schemaVersion = if (random.nextBoolean()) 1 else 3))
        mutations.add(doc.copy(quizSettings = doc.quizSettings.copy(targetBand = "BAND_9_5")))
        mutations.add(doc.copy(quizSettings = doc.quizSettings.copy(quizGeneratorModelId = "invalid model/id")))
        mutations.add(
            doc.copy(reminderSettings = doc.reminderSettings.copy(hour = if (random.nextBoolean()) -1 else 24)),
        )
        if (doc.dailyQuizzes.isNotEmpty()) {
            val first = doc.dailyQuizzes.first()
            mutations.add(doc.copy(dailyQuizzes = doc.dailyQuizzes + first))
            mutations.add(
                doc.copy(dailyQuizzes = listOf(first.copy(dateKey = "2026-02-30")) + doc.dailyQuizzes.drop(1)),
            )
            mutations.add(doc.copy(dailyQuizzes = listOf(first.copy(questionsJson = "[]")) + doc.dailyQuizzes.drop(1)))
        }
        return mutations
    }

    private fun sentinelWipeDocument(trial: Int) =
        LocalBackupDocument(
            schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = 1L,
            dailyQuizzes =
                listOf(
                    LocalBackupValidatorTest
                        .validDocument()
                        .dailyQuizzes
                        .first()
                        .copy(dateKey = "2025-01-01"),
                ),
            quizSettings =
                BackupQuizSettings(
                    targetBand = TargetBand.BAND_7_5.name,
                    quizGeneratorModelId = "wipe-gen-$trial",
                    translationEvaluatorModelId = "wipe-eval-$trial",
                ),
            reminderSettings = BackupReminderSettings(false, 21, 0),
        )

    private class ReverseFakeCipher : AesGcmCipher {
        override fun encrypt(plaintext: ByteArray): EncryptedPayload =
            EncryptedPayload(
                ciphertext = plaintext.reversedArray(),
                iv = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
            )

        override fun decrypt(payload: EncryptedPayload): ByteArray = payload.ciphertext.reversedArray()
    }

    private class FakeQuizSettingsRepository(
        initial: QuizSettings,
    ) : QuizSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeQuizSettings(): Flow<QuizSettings> = flow

        override fun getQuizSettings(): QuizSettings = flow.value

        override fun saveQuizSettings(settings: QuizSettings) {
            flow.value = settings
        }
    }

    private class FakeReminderSettingsRepository(
        initial: ReminderSettings,
    ) : ReminderSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeReminderSettings(): Flow<ReminderSettings> = flow

        override fun getReminderSettings(): ReminderSettings = flow.value

        override fun saveReminderSettings(settings: ReminderSettings) {
            flow.value = settings
        }
    }

    private class RecordingScheduler : DailyReminderScheduler {
        val scheduledNext = mutableListOf<ReminderSettings>()
        var cancelCount = 0

        override fun scheduleNext(settings: ReminderSettings) {
            scheduledNext.add(settings)
        }

        override fun scheduleTomorrow(settings: ReminderSettings) = Unit

        override fun cancel() {
            cancelCount++
        }

        fun reset() {
            scheduledNext.clear()
            cancelCount = 0
        }
    }

    companion object {
        private const val SEED = 20261229L
        private const val TRIAL_COUNT = 80
    }
}
