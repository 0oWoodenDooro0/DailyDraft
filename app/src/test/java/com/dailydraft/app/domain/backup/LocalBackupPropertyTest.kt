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
import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.quiz.AdaptiveDifficultyCalculator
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
 * Property-based verification for Local Backup v2/v3 (ADR-0004, ADR-0005 & ADR-0007).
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
                vocabularyDao = database.vocabularyDao(),
                categoryDifficultyDao = database.categoryDifficultyDao(),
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
    fun randomizedV3DatasetsRoundTripExcludeSecretAndRejectMutationsWithoutDbChange() =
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
                assertEquals(doc.vocabularyEntries.size, parsed.summary.vocabularyEntryCount)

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
            assertTrue("Expected >500 rejected mutations, got $mutationsRejected", mutationsRejected > 500)
        }

    @Test
    fun v2BackupsRestoreWithoutVocabAndDeterministicallyReseedCategoryDifficulty() =
        runTest {
            val random = Random(SEED + 1)
            val quizSettingsRepo = FakeQuizSettingsRepository(QuizSettings(TargetBand.BAND_7_5))
            val reminderRepo = FakeReminderSettingsRepository(ReminderSettings())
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

            for (trial in 1..20) {
                val v3Doc = generateValidDocument(random, trial)
                store.replaceAll(v3Doc)

                val v2Doc =
                    LocalBackupDocument(
                        schemaVersion = LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION,
                        exportedAtMillis = fixedClock.millis(),
                        dailyQuizzes =
                            v3Doc.dailyQuizzes.map { q ->
                                q.copy(categoryBandsJson = "{}", targetVocabularyWordsJson = "[]")
                            },
                        quizSettings = v3Doc.quizSettings,
                        reminderSettings = v3Doc.reminderSettings,
                    )
                val v2Json = LocalBackupValidator.encode(v2Doc)
                val parsed = coordinator.prepareRestore(v2Json)
                assertTrue("Trial $trial: v2 JSON rejected: $parsed", parsed is BackupParseResult.Valid)
                assertEquals(0, (parsed as BackupParseResult.Valid).summary.vocabularyEntryCount)

                val outcome = coordinator.confirmRestore(parsed.document)
                assertTrue("Trial $trial: v2 restore failed: $outcome", outcome is RestoreOutcome.Success)

                val snapshot = store.readSnapshot()
                assertTrue(
                    "Trial $trial: expected empty vocabulary after v2 restore",
                    snapshot.vocabularyEntries.isEmpty(),
                )
                val domainQuizzes =
                    snapshot.dailyQuizzes.map { q ->
                        com.dailydraft.app.domain.model.DailyQuiz(
                            dateKey = q.dateKey,
                            targetBand = TargetBand.valueOf(q.targetBand),
                            questions = json.decodeFromString(q.questionsJson),
                            translationPrompt = json.decodeFromString(q.translationPromptJson),
                            translationAnswer = q.translationAnswer,
                            translationEvaluation = q.translationEvaluationJson?.let { json.decodeFromString(it) },
                            selfChecked = q.selfChecked,
                            generationModelId = q.generationModelId,
                            createdAt = q.createdAt,
                            completedAt = q.completedAt,
                        )
                    }
                val expectedDifficulties =
                    AdaptiveDifficultyCalculator
                        .replayHistory(
                            allQuizzes = domainQuizzes,
                            targetBand = TargetBand.valueOf(v2Doc.quizSettings.targetBand),
                            updatedAt = v2Doc.exportedAtMillis,
                        ).map {
                            BackupCategoryDifficulty(
                                category = it.category.name,
                                currentBandTenths = it.currentBand.tenths,
                                consecutiveHighScoreCount = it.consecutiveHighScoreCount,
                                lastScorePercent = it.lastScorePercent,
                                lastDelta = it.lastDelta.name,
                                updatedAt = it.updatedAt,
                            )
                        }.sortedBy { it.category }
                assertEquals(expectedDifficulties, snapshot.categoryDifficulties)
            }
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
                val categoryBands =
                    if (random.nextBoolean()) {
                        QuestionCategory.entries.associateWith {
                            AdaptiveBand.entries[random.nextInt(AdaptiveBand.entries.size)].numericValue
                        }
                    } else {
                        emptyMap()
                    }
                val targetWords =
                    if (random.nextBoolean()) {
                        listOf("ubiquitous", "mitigate").take(random.nextInt(1, 3))
                    } else {
                        emptyList()
                    }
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
                    categoryBandsJson = json.encodeToString(categoryBands),
                    targetVocabularyWordsJson = json.encodeToString(targetWords),
                )
            }

        val vocabCount = if (trial == 1) 0 else random.nextInt(0, 5)
        val vocabEntries =
            (0 until vocabCount).map { idx ->
                val word = "word$trial$idx"
                val encounters = random.nextInt(0, 5)
                val correct = if (encounters == 0) 0 else random.nextInt(0, encounters + 1)
                BackupVocabularyEntry(
                    normalizedWord = word,
                    displayWord = word.replaceFirstChar { it.uppercase() },
                    partOfSpeech = if (random.nextBoolean()) "adj." else "",
                    meaningZh = if (random.nextBoolean()) "釋義 $idx" else "",
                    collocationOrExample = if (random.nextBoolean()) "example $word" else "",
                    sourceDateKey = if (random.nextBoolean()) baseDate.minusDays(idx.toLong()).toString() else null,
                    sourceQuestionIndex = if (random.nextBoolean()) random.nextInt(0, 10) else null,
                    sourceContextSentence = if (random.nextBoolean()) "Context for $word." else null,
                    masteryState = MasteryState.entries[random.nextInt(MasteryState.entries.size)].name,
                    lookupStatus = LookupStatus.entries[random.nextInt(LookupStatus.entries.size)].name,
                    intervalDays = listOf(1, 3, 7, 14, 30)[random.nextInt(5)],
                    nextReviewDate = baseDate.plusDays(random.nextInt(0, 10).toLong()).toString(),
                    unfamiliarMarkCount = random.nextInt(0, 5),
                    contextEncounterCount = encounters,
                    contextCorrectCount = correct,
                    createdAt = 1_734_000_000_000L + idx * 1_000L,
                    updatedAt = 1_734_100_000_000L + idx * 1_000L,
                    lastReviewedAt = if (random.nextBoolean()) 1_734_100_000_000L else null,
                )
            }

        val includeDifficulties = trial != 1 && (quizzes.any { it.completedAt != null } || random.nextBoolean())
        val categoryDifficulties =
            if (includeDifficulties) {
                QuestionCategory.entries.map { category ->
                    BackupCategoryDifficulty(
                        category = category.name,
                        currentBandTenths = AdaptiveBand.entries[random.nextInt(AdaptiveBand.entries.size)].tenths,
                        consecutiveHighScoreCount = random.nextInt(0, 2),
                        lastScorePercent = if (random.nextBoolean()) random.nextInt(0, 101) else null,
                        lastDelta = DifficultyDelta.entries[random.nextInt(DifficultyDelta.entries.size)].name,
                        updatedAt = fixedClock.millis(),
                    )
                }
            } else {
                emptyList()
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
            vocabularyEntries = vocabEntries,
            categoryDifficulties = categoryDifficulties,
        )
    }

    private fun buildInvalidMutations(
        doc: LocalBackupDocument,
        random: Random,
    ): List<LocalBackupDocument> {
        val mutations = mutableListOf<LocalBackupDocument>()
        mutations.add(doc.copy(schemaVersion = if (random.nextBoolean()) 1 else 4))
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
            mutations.add(
                doc.copy(
                    dailyQuizzes =
                        listOf(first.copy(categoryBandsJson = """{"VOCABULARY":4.5}""")) + doc.dailyQuizzes.drop(1),
                ),
            )
            mutations.add(
                doc.copy(
                    dailyQuizzes =
                        listOf(first.copy(targetVocabularyWordsJson = "[123]")) + doc.dailyQuizzes.drop(1),
                ),
            )
        }
        if (doc.vocabularyEntries.isNotEmpty()) {
            val firstVocab = doc.vocabularyEntries.first()
            mutations.add(doc.copy(vocabularyEntries = doc.vocabularyEntries + firstVocab))
            mutations.add(
                doc.copy(
                    vocabularyEntries =
                        listOf(firstVocab.copy(intervalDays = 0)) + doc.vocabularyEntries.drop(1),
                ),
            )
            mutations.add(
                doc.copy(
                    vocabularyEntries =
                        listOf(firstVocab.copy(masteryState = "INVALID")) + doc.vocabularyEntries.drop(1),
                ),
            )
        }
        if (doc.categoryDifficulties.isNotEmpty()) {
            val firstDiff = doc.categoryDifficulties.first()
            mutations.add(doc.copy(categoryDifficulties = doc.categoryDifficulties + firstDiff))
            mutations.add(
                doc.copy(
                    categoryDifficulties =
                        listOf(firstDiff.copy(currentBandTenths = 63)) + doc.categoryDifficulties.drop(1),
                ),
            )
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
