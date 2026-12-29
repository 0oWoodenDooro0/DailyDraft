package com.dailydraft.app.domain.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.backup.RoomLocalBackupStore
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.repository.EncryptedApiKeyStore
import com.dailydraft.app.data.repository.RoomWeeklyDigestRepository
import com.dailydraft.app.data.security.AesGcmCipher
import com.dailydraft.app.data.security.EncryptedPayload
import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.digest.PracticeSentence
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ModelSettingsRepository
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
import java.time.ZoneId
import kotlin.random.Random

/**
 * Property-based verification for Local Backup & Restore and Plain-Text Diary Export (ADR-0004).
 *
 * Certainty level:
 * - `sampled`: 120 deterministic seeded randomized valid datasets (seed = 20261229L) exercising
 *   full serialize -> validate -> deserialize -> Room Replace-All -> re-export round-trip fidelity,
 *   secret exclusion across both backup JSON and plain-text export, and zero DB/settings mutation
 *   under corrupted/mutated payloads.
 * - Assumptions & exclusions: single-threaded coroutine execution via `runTest`, Robolectric
 *   in-memory SQLite (schema v2), fixed clock/zone (`Asia/Taipei`), no real Android Keystore
 *   hardware (uses deterministic in-memory AES-GCM fake cipher to verify `EncryptedApiKeyStore`
 *   remains untouched).
 */
@RunWith(RobolectricTestRunner::class)
class LocalBackupPropertyTest {
    private lateinit var context: Context
    private lateinit var database: DailyDraftDatabase
    private lateinit var store: RoomLocalBackupStore
    private lateinit var weeklyDigestRepository: RoomWeeklyDigestRepository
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
                diaryEntryDao = database.diaryEntryDao(),
                reviewDao = database.reviewDao(),
                vocabularyDao = database.vocabularyDao(),
                vocabularyUsageDao = database.vocabularyUsageDao(),
                weeklyDigestDao = database.weeklyDigestDao(),
                transactionRunner = transactionRunner,
            )
        weeklyDigestRepository = RoomWeeklyDigestRepository(database.weeklyDigestDao())
        val prefs = context.getSharedPreferences("prop_test_secure_prefs", Context.MODE_PRIVATE)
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
    fun randomizedDatasetsRoundTripExcludeSentinelSecretAndRejectMutationsWithoutDbChange() =
        runTest {
            val random = Random(SEED)
            val sentinelSecret = "AIzaSySENTINEL_BACKUP_SECRET_KEY_987654321"
            assertTrue(apiKeyStore.saveApiKey(sentinelSecret).isSuccess)

            var mutationsRejected = 0
            var emptyDatasets = 0

            for (trial in 1..TRIAL_COUNT) {
                val doc = generateValidDocument(random, trial)
                if (doc.diaryEntries.isEmpty()) emptyDatasets++

                val modelRepo =
                    FakeModelSettingsRepository(
                        ReviewSettings(doc.settings.standardModelId, doc.settings.deeperModelId),
                    )
                val reminderRepo =
                    FakeReminderSettingsRepository(
                        ReminderSettings(
                            doc.settings.reminderEnabled,
                            doc.settings.reminderHour,
                            doc.settings.reminderMinute,
                        ),
                    )
                val scheduler = RecordingScheduler()
                val coordinator =
                    LocalBackupCoordinator(
                        localBackupStore = store,
                        modelSettingsRepository = modelRepo,
                        reminderSettingsRepository = reminderRepo,
                        dailyReminderScheduler = scheduler,
                        degradedEventLogger = DegradedEventLogger { _, _ -> },
                        clock = fixedClock,
                        zoneId = zoneId,
                    )

                // Seed Room directly with trial dataset via Replace-All
                store.replaceAll(doc)

                // 1. Export backup JSON & plain-text diary
                val exportedJson = coordinator.exportBackupJson()
                val exportedText = coordinator.exportPlainTextDiary()

                // 2. Secret exclusion invariant: sentinel key never leaks anywhere
                assertFalse(
                    "Trial $trial: backup JSON leaked sentinel API key!",
                    exportedJson.contains(sentinelSecret),
                )
                assertFalse(
                    "Trial $trial: backup JSON contains unexpected 'apiKey' field!",
                    exportedJson.contains("apiKey", ignoreCase = true),
                )
                assertFalse(
                    "Trial $trial: plain-text diary leaked sentinel API key!",
                    exportedText.contains(sentinelSecret),
                )
                assertEquals(
                    "Trial $trial: API key store altered during export",
                    sentinelSecret,
                    apiKeyStore.getApiKey(),
                )

                // 3. Parse & validate exported JSON
                val parseResult = coordinator.prepareRestore(exportedJson)
                assertTrue(
                    "Trial $trial: valid export failed validation: $parseResult",
                    parseResult is BackupParseResult.Valid,
                )
                val parsed = parseResult as BackupParseResult.Valid
                assertEquals(
                    "Trial $trial: summary entryCount mismatch",
                    doc.diaryEntries.size,
                    parsed.summary.entryCount,
                )
                assertEquals("Trial $trial: summary reviewCount mismatch", doc.reviews.size, parsed.summary.reviewCount)
                assertEquals(
                    "Trial $trial: summary vocabCount mismatch",
                    doc.vocabularyItems.size,
                    parsed.summary.vocabularyCount,
                )
                assertEquals(
                    "Trial $trial: summary digestCount mismatch",
                    doc.weeklyDigests.size,
                    parsed.summary.weeklyDigestCount,
                )

                // 4. Replace DB with unrelated sentinel data and mutate settings before restoring
                val wipeDoc = sentinelWipeDocument(trial)
                store.replaceAll(wipeDoc)
                modelRepo.saveSettings("other-std", "other-deep")
                reminderRepo.saveReminderSettings(ReminderSettings(!doc.settings.reminderEnabled, 0, 0))
                scheduler.reset()

                // 5. Restore and verify exact round-trip equivalence + scheduler sync + API key untouched
                val restoreOutcome = coordinator.confirmRestore(parsed.document)
                assertTrue(
                    "Trial $trial: confirmRestore failed: $restoreOutcome",
                    restoreOutcome is RestoreOutcome.Success,
                )

                val reExportedJson = coordinator.exportBackupJson()
                assertEquals("Trial $trial: re-exported JSON drifted after round-trip", exportedJson, reExportedJson)
                val decodedDigests = weeklyDigestRepository.getAllDigests()
                assertEquals("Trial $trial: decoded digest count mismatch", doc.weeklyDigests.size, decodedDigests.size)
                val expectedPatternsById =
                    doc.weeklyDigests.associate {
                        it.id to json.decodeFromString<List<MistakePattern>>(it.patternsJson)
                    }
                for (decoded in decodedDigests) {
                    assertEquals(
                        "Trial $trial: restored digest ${decoded.id} patterns mismatch",
                        expectedPatternsById[decoded.id],
                        decoded.patterns,
                    )
                }
                assertEquals(
                    "Trial $trial: model settings not restored",
                    ReviewSettings(doc.settings.standardModelId, doc.settings.deeperModelId),
                    modelRepo.getSettings(),
                )
                val expectedReminder =
                    ReminderSettings(
                        doc.settings.reminderEnabled,
                        doc.settings.reminderHour,
                        doc.settings.reminderMinute,
                    )
                assertEquals(
                    "Trial $trial: reminder settings not restored",
                    expectedReminder,
                    reminderRepo.getReminderSettings(),
                )
                if (expectedReminder.enabled) {
                    assertEquals(
                        "Trial $trial: expected scheduleNext",
                        listOf(expectedReminder),
                        scheduler.scheduledNext,
                    )
                    assertEquals(0, scheduler.cancelCount)
                } else {
                    assertTrue("Trial $trial: expected no scheduleNext", scheduler.scheduledNext.isEmpty())
                    assertEquals(1, scheduler.cancelCount)
                }
                assertEquals(
                    "Trial $trial: API key store altered during restore",
                    sentinelSecret,
                    apiKeyStore.getApiKey(),
                )

                // 6. Mutation rejection with ZERO DB & settings mutation
                val snapshotBeforeMutations = store.readSnapshot()
                val modelsBefore = modelRepo.getSettings()
                val reminderBefore = reminderRepo.getReminderSettings()
                scheduler.reset()

                val badJsonMutations =
                    listOf(
                        exportedJson.dropLast(random.nextInt(1, 15).coerceAtMost(exportedJson.length)),
                        "$exportedJson garbage",
                    )
                for (badJson in badJsonMutations) {
                    assertTrue(
                        "Trial $trial: corrupted JSON was accepted",
                        coordinator.prepareRestore(badJson) is BackupParseResult.Invalid,
                    )
                    assertEquals(snapshotBeforeMutations, store.readSnapshot())
                    mutationsRejected++
                }

                val badDocMutations = buildInvalidMutations(doc, random)
                for (badDoc in badDocMutations) {
                    val badDocResult = coordinator.confirmRestore(badDoc)
                    assertTrue(
                        "Trial $trial: mutated doc was accepted: $badDocResult",
                        badDocResult is RestoreOutcome.InvalidBackup,
                    )
                    assertEquals(
                        "Trial $trial: DB mutated on rejected restore!",
                        snapshotBeforeMutations,
                        store.readSnapshot(),
                    )
                    assertEquals(modelsBefore, modelRepo.getSettings())
                    assertEquals(reminderBefore, reminderRepo.getReminderSettings())
                    assertTrue(scheduler.scheduledNext.isEmpty())
                    assertEquals(0, scheduler.cancelCount)
                    mutationsRejected++
                }
            }

            assertTrue("Expected at least 1 empty dataset among $TRIAL_COUNT trials", emptyDatasets >= 1)
            assertTrue("Expected >500 rejected mutations, got $mutationsRejected", mutationsRejected > 500)
            println(
                "LOCAL_BACKUP_PROPERTY_SAMPLED seed=$SEED trials=$TRIAL_COUNT emptyDatasets=$emptyDatasets mutationsRejected=$mutationsRejected",
            )
        }

    private fun generateValidDocument(
        random: Random,
        trial: Int,
    ): LocalBackupDocument {
        val entryCount = if (trial == 1) 0 else random.nextInt(0, 8)
        val entries =
            (1..entryCount).map { idx ->
                val id = (trial * 100L) + idx
                val status = ReviewStatus.entries[random.nextInt(ReviewStatus.entries.size)]
                val pendingDepth =
                    if (status == ReviewStatus.PENDING_REVIEW || status == ReviewStatus.REVIEW_FAILED) {
                        ReviewDepth.entries[random.nextInt(ReviewDepth.entries.size)].name
                    } else {
                        null
                    }
                val createdAt = 1_730_000_000_000L + random.nextLong(0L, 500_000_000L)
                val wordCount = random.nextInt(0, 350)
                BackupDiaryEntry(
                    id = id,
                    body = "Trial $trial entry $idx with punctuation, \"quotes\", and\nnewlines.",
                    wordCount = wordCount,
                    reviewStatus = status.name,
                    pendingReviewDepth = pendingDepth,
                    createdAt = createdAt,
                    updatedAt = createdAt + random.nextLong(0L, 60_000L),
                )
            }

        val reviewCount = if (entries.isEmpty()) 0 else random.nextInt(0, 12)
        val reviews =
            (1..reviewCount).map { idx ->
                val entry = entries[random.nextInt(entries.size)]
                val id = (trial * 1000L) + idx
                val grammarBand = randomBand(random)
                val lexicalBand = randomBand(random)
                val corrections =
                    if (random.nextBoolean()) {
                        listOf(
                            GrammarCorrection(
                                startOffset = 0,
                                endOffset = 5,
                                originalExcerpt = "Trial",
                                correctedText = "Sample",
                                category = listOf("Articles", "Verb Tense", "Prepositions")[random.nextInt(3)],
                                explanation = "Clarity check.",
                            ),
                        )
                    } else {
                        emptyList()
                    }
                val upgrades =
                    if (random.nextBoolean()) {
                        listOf(
                            VocabularyUpgrade(
                                expression = "vivid detail",
                                explanation = "Natural collocation.",
                                exampleSentence = "She recalled the trip in vivid detail.",
                            ),
                        )
                    } else {
                        emptyList()
                    }
                BackupReview(
                    id = id,
                    entryId = entry.id,
                    reviewedTextSnapshot = entry.body,
                    depth = ReviewDepth.entries[random.nextInt(ReviewDepth.entries.size)].name,
                    modelId = if (random.nextBoolean()) "gemini-3.5-flash-lite" else "gemini-3-flash-preview",
                    grammarBand = grammarBand,
                    lexicalBand = lexicalBand,
                    correctionsJson = json.encodeToString(corrections),
                    vocabularyUpgradesJson = json.encodeToString(upgrades),
                    naturalRewrite = "Rewritten entry $id.",
                    dailyFocus = "Focus $id.",
                    createdAt = entry.createdAt + random.nextLong(1_000L, 120_000L),
                )
            }

        val vocabCount = random.nextInt(0, 7)
        val vocabItems =
            (1..vocabCount).map { idx ->
                val id = (trial * 200L) + idx
                val linkMode = random.nextInt(3)
                val chosenReview =
                    if (reviews.isNotEmpty() &&
                        linkMode == 2
                    ) {
                        reviews[random.nextInt(reviews.size)]
                    } else {
                        null
                    }
                val sourceEntryId =
                    when {
                        chosenReview != null -> chosenReview.entryId
                        entries.isNotEmpty() && linkMode == 1 -> entries[random.nextInt(entries.size)].id
                        else -> null
                    }
                val sourceReviewId = chosenReview?.id
                val stage = MasteryStage.entries[random.nextInt(MasteryStage.entries.size)]
                val practiceCount = random.nextInt(0, 10)
                BackupVocabularyItem(
                    id = id,
                    expression = "Phrase $trial-$idx",
                    normalizedExpression = "phrase $trial-$idx",
                    explanation = "Meaning $idx",
                    exampleSentence = "Example sentence $idx.",
                    sourceEntryId = sourceEntryId,
                    sourceReviewId = sourceReviewId,
                    stage = stage.name,
                    practiceCount = practiceCount,
                    lastPracticedAt = if (practiceCount > 0) 1_735_000_000_000L + idx else null,
                    createdAt = 1_731_000_000_000L + idx,
                )
            }

        val usageSet = LinkedHashSet<Pair<Long, Long>>()
        if (vocabItems.isNotEmpty() && entries.isNotEmpty()) {
            val targetUsages = random.nextInt(0, 10)
            repeat(targetUsages) {
                val v = vocabItems[random.nextInt(vocabItems.size)].id
                val e = entries[random.nextInt(entries.size)].id
                usageSet.add(v to e)
            }
        }
        val usages =
            usageSet.mapIndexed { idx, (v, e) ->
                BackupVocabularyUsage(v, e, 1_732_000_000_000L + idx)
            }

        val digestCount = random.nextInt(0, 5)
        val digests =
            (1..digestCount).map { idx ->
                val start = 1_730_000_000_000L + idx * 1_000_000L
                val isAi = random.nextBoolean()
                BackupWeeklyDigest(
                    id = (trial * 300L) + idx,
                    windowStartMillis = start,
                    windowEndMillis = start + 7L * 86_400_000L,
                    sourceEntryCount = random.nextInt(0, 15),
                    sourceCorrectionCount = random.nextInt(0, 40),
                    isAiGenerated = isAi,
                    modelId = if (isAi) "gemini-3.5-flash-lite" else null,
                    patternsJson =
                        if (isAi) {
                            json.encodeToString(
                                listOf(
                                    MistakePattern(
                                        title = "Articles",
                                        category = "Articles",
                                        occurrenceCount = 2,
                                        summary = "Missing articles before singular nouns.",
                                        examples = listOf("buy book -> buy a book"),
                                        practiceSentences =
                                            listOf(
                                                PracticeSentence(
                                                    prompt = "I read book in the morning.",
                                                    suggestedCorrection = "I read a book in the morning.",
                                                    focusNote = "Use 'a' before singular countable nouns.",
                                                ),
                                            ),
                                    ),
                                ),
                            )
                        } else {
                            "[]"
                        },
                    createdAt = start + 8L * 86_400_000L,
                )
            }

        return LocalBackupDocument(
            schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = fixedClock.millis(),
            diaryEntries = entries,
            reviews = reviews,
            vocabularyItems = vocabItems,
            vocabularyUsages = usages,
            weeklyDigests = digests,
            settings =
                BackupSettings(
                    standardModelId = if (random.nextBoolean()) "gemini-3.5-flash-lite" else "custom-std-$trial",
                    deeperModelId = if (random.nextBoolean()) "gemini-3-flash-preview" else "custom-deep-$trial",
                    reminderEnabled = random.nextBoolean(),
                    reminderHour = random.nextInt(0, 24),
                    reminderMinute = random.nextInt(0, 60),
                ),
        )
    }

    private fun buildInvalidMutations(
        doc: LocalBackupDocument,
        random: Random,
    ): List<LocalBackupDocument> {
        val mutations = mutableListOf<LocalBackupDocument>()
        mutations.add(doc.copy(schemaVersion = if (random.nextBoolean()) 0 else 2))
        mutations.add(doc.copy(settings = doc.settings.copy(reminderHour = if (random.nextBoolean()) -1 else 24)))
        mutations.add(doc.copy(settings = doc.settings.copy(standardModelId = "invalid model/id")))

        if (doc.diaryEntries.isNotEmpty()) {
            mutations.add(doc.copy(diaryEntries = doc.diaryEntries + doc.diaryEntries.first()))
        }
        if (doc.reviews.isNotEmpty()) {
            val first = doc.reviews.first()
            mutations.add(doc.copy(reviews = listOf(first.copy(entryId = 999_999_999L)) + doc.reviews.drop(1)))
            val badBand = listOf(0.5, 9.5, 6.25, Double.NaN)[random.nextInt(4)]
            mutations.add(doc.copy(reviews = listOf(first.copy(grammarBand = badBand)) + doc.reviews.drop(1)))
        }
        if (doc.vocabularyItems.isNotEmpty()) {
            val first = doc.vocabularyItems.first()
            mutations.add(
                doc.copy(
                    vocabularyItems = listOf(first.copy(sourceEntryId = 888_888_888L)) + doc.vocabularyItems.drop(1),
                ),
            )
        }
        if (doc.vocabularyUsages.isNotEmpty()) {
            val first = doc.vocabularyUsages.first()
            mutations.add(
                doc.copy(
                    vocabularyUsages = listOf(first.copy(vocabItemId = 777_777_777L)) + doc.vocabularyUsages.drop(1),
                ),
            )
        }
        if (doc.weeklyDigests.isNotEmpty()) {
            val first = doc.weeklyDigests.first()
            mutations.add(
                doc.copy(
                    weeklyDigests = listOf(first.copy(sourceEntryCount = -1)) + doc.weeklyDigests.drop(1),
                ),
            )
            val badPatternJson =
                listOf(
                    """[{"title":"Articles","count":2}]""",
                    """[{"title":" ","category":"Articles","occurrenceCount":1,"summary":"Sum","examples":[],"practiceSentences":[]}]""",
                    """[{"title":"Articles","category":"Articles","occurrenceCount":0,"summary":"Sum","examples":[],"practiceSentences":[]}]""",
                    """[{"title":"Articles","category":"Articles","occurrenceCount":1,"summary":"Sum","examples":[],"practiceSentences":[{"prompt":"","suggestedCorrection":"Fix","focusNote":"Note"}]}]""",
                )[random.nextInt(4)]
            mutations.add(
                doc.copy(
                    weeklyDigests = listOf(first.copy(patternsJson = badPatternJson)) + doc.weeklyDigests.drop(1),
                ),
            )
        }
        return mutations
    }

    private fun sentinelWipeDocument(trial: Int) =
        LocalBackupDocument(
            schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = 1L,
            diaryEntries =
                listOf(
                    BackupDiaryEntry(9_999_000L + trial, "Sentinel wipe entry.", 3, "DRAFT", null, 1L, 1L),
                ),
            reviews = emptyList(),
            vocabularyItems = emptyList(),
            vocabularyUsages = emptyList(),
            weeklyDigests = emptyList(),
            settings = BackupSettings("gemini-3.5-flash-lite", "gemini-3-flash-preview", false, 21, 0),
        )

    private fun randomBand(random: Random): Double = 1.0 + random.nextInt(0, 17) * 0.5

    private class ReverseFakeCipher : AesGcmCipher {
        override fun encrypt(plaintext: ByteArray): EncryptedPayload =
            EncryptedPayload(
                ciphertext = plaintext.reversedArray(),
                iv = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
            )

        override fun decrypt(payload: EncryptedPayload): ByteArray = payload.ciphertext.reversedArray()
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
            val updated = ReviewSettings(standardModelId, deeperModelId)
            flow.value = updated
            return Result.success(updated)
        }

        override fun resetToDefaults(): ReviewSettings = ReviewSettings().also { flow.value = it }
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
        private const val TRIAL_COUNT = 120
    }
}
