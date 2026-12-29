package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.digest.PracticeSentence
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupValidatorTest {
    @Test
    fun acceptsValidCompleteDocumentAndComputesSummary() {
        val doc = validDocument()
        val encoded = LocalBackupValidator.encode(doc)

        val parsed = LocalBackupValidator.parseAndValidate(encoded)

        assertTrue("Expected valid backup, got $parsed", parsed is BackupParseResult.Valid)
        val valid = parsed as BackupParseResult.Valid
        assertEquals(doc, valid.document)
        assertEquals(
            BackupSummary(
                entryCount = 2,
                reviewCount = 2,
                vocabularyCount = 1,
                weeklyDigestCount = 1,
                exportedAtMillis = 1_735_000_000_000L,
            ),
            valid.summary,
        )
    }

    @Test
    fun acceptsEmptyCollectionsWithValidSettings() {
        val doc =
            LocalBackupDocument(
                schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                exportedAtMillis = 1_000L,
                diaryEntries = emptyList(),
                reviews = emptyList(),
                vocabularyItems = emptyList(),
                vocabularyUsages = emptyList(),
                weeklyDigests = emptyList(),
                settings =
                    BackupSettings(
                        standardModelId = "gemini-3.5-flash-lite",
                        deeperModelId = "gemini-3-flash-preview",
                        reminderEnabled = false,
                        reminderHour = 21,
                        reminderMinute = 0,
                    ),
            )

        val result = LocalBackupValidator.parseAndValidate(LocalBackupValidator.encode(doc))

        assertTrue(result is BackupParseResult.Valid)
        assertEquals(
            BackupSummary(0, 0, 0, 0, 1_000L),
            (result as BackupParseResult.Valid).summary,
        )
    }

    @Test
    fun rejectsBlankMalformedTruncatedAndTrailingJson() {
        val encoded = LocalBackupValidator.encode(validDocument())
        val invalidPayloads =
            listOf(
                "",
                "   \n\t ",
                "{not-json",
                encoded.dropLast(5),
                "$encoded trailing",
                "[]",
                "{}",
            )
        for (payload in invalidPayloads) {
            val result = LocalBackupValidator.parseAndValidate(payload)
            assertTrue("Expected invalid for payload='$payload', got $result", result is BackupParseResult.Invalid)
        }
    }

    @Test
    fun rejectsMissingOrUnsupportedSchemaVersion() {
        val v2 = validDocument().copy(schemaVersion = 2)
        assertTrue(LocalBackupValidator.validate(v2) is BackupValidationResult.Invalid)

        val v0 = validDocument().copy(schemaVersion = 0)
        assertTrue(LocalBackupValidator.validate(v0) is BackupValidationResult.Invalid)

        val missingSchemaJson =
            LocalBackupValidator
                .encode(validDocument())
                .replace(Regex(""""schemaVersion":\s*1,\s*"""), "")
        assertTrue(LocalBackupValidator.parseAndValidate(missingSchemaJson) is BackupParseResult.Invalid)
    }

    @Test
    fun rejectsInvalidEnumNames() {
        val base = validDocument()
        assertInvalid(base.copy(diaryEntries = listOf(base.diaryEntries[0].copy(reviewStatus = "UNKNOWN"))))
        assertInvalid(base.copy(diaryEntries = listOf(base.diaryEntries[0].copy(pendingReviewDepth = "ULTRA"))))
        assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(depth = "DEEP"))))
        assertInvalid(base.copy(vocabularyItems = listOf(base.vocabularyItems[0].copy(stage = "FLUENT"))))
    }

    @Test
    fun rejectsInvalidBandScores() {
        val base = validDocument()
        val badBands =
            listOf(0.5, 0.0, -1.0, 9.5, 6.25, 6.3, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (bad in badBands) {
            assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(grammarBand = bad))))
            assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(lexicalBand = bad))))
        }
    }

    @Test
    fun rejectsInvalidSettingsReminderTimeAndModelIds() {
        val base = validDocument()
        assertInvalid(base.copy(settings = base.settings.copy(reminderHour = -1)))
        assertInvalid(base.copy(settings = base.settings.copy(reminderHour = 24)))
        assertInvalid(base.copy(settings = base.settings.copy(reminderMinute = -1)))
        assertInvalid(base.copy(settings = base.settings.copy(reminderMinute = 60)))
        assertInvalid(base.copy(settings = base.settings.copy(standardModelId = "")))
        assertInvalid(base.copy(settings = base.settings.copy(standardModelId = "bad model/id")))
        assertInvalid(base.copy(settings = base.settings.copy(deeperModelId = "bad?id")))
        assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(modelId = "  "))))
    }

    @Test
    fun rejectsNonPositiveIdsAndDuplicatePrimaryOrUniqueKeys() {
        val base = validDocument()
        assertInvalid(base.copy(diaryEntries = listOf(base.diaryEntries[0].copy(id = 0L))))
        assertInvalid(base.copy(diaryEntries = listOf(base.diaryEntries[0].copy(id = -5L))))
        assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(id = 0L))))
        assertInvalid(base.copy(vocabularyItems = listOf(base.vocabularyItems[0].copy(id = -1L))))
        assertInvalid(base.copy(weeklyDigests = listOf(base.weeklyDigests[0].copy(id = 0L))))

        // Duplicate diary entry ID
        assertInvalid(base.copy(diaryEntries = listOf(base.diaryEntries[0], base.diaryEntries[0])))
        // Duplicate review ID
        assertInvalid(base.copy(reviews = listOf(base.reviews[0], base.reviews[0])))
        // Duplicate vocab ID
        assertInvalid(
            base.copy(
                vocabularyItems =
                    listOf(
                        base.vocabularyItems[0],
                        base.vocabularyItems[0].copy(normalizedExpression = "other"),
                    ),
            ),
        )
        // Duplicate vocab normalizedExpression (SQLite unique index)
        assertInvalid(
            base.copy(vocabularyItems = listOf(base.vocabularyItems[0], base.vocabularyItems[0].copy(id = 99L))),
        )
        // Duplicate usage composite PK
        assertInvalid(base.copy(vocabularyUsages = listOf(base.vocabularyUsages[0], base.vocabularyUsages[0])))
        // Duplicate digest ID
        assertInvalid(base.copy(weeklyDigests = listOf(base.weeklyDigests[0], base.weeklyDigests[0])))
    }

    @Test
    fun rejectsNegativeCountsAndCorruptWindowBounds() {
        val base = validDocument()
        assertInvalid(base.copy(diaryEntries = listOf(base.diaryEntries[0].copy(wordCount = -1))))
        assertInvalid(base.copy(vocabularyItems = listOf(base.vocabularyItems[0].copy(practiceCount = -1))))
        assertInvalid(base.copy(weeklyDigests = listOf(base.weeklyDigests[0].copy(sourceEntryCount = -1))))
        assertInvalid(base.copy(weeklyDigests = listOf(base.weeklyDigests[0].copy(sourceCorrectionCount = -1))))
        assertInvalid(
            base.copy(
                weeklyDigests =
                    listOf(
                        base.weeklyDigests[0].copy(windowStartMillis = 5_000L, windowEndMillis = 4_000L),
                    ),
            ),
        )
    }

    @Test
    fun rejectsBrokenForeignKeyReferences() {
        val base = validDocument()
        // Review references missing entry
        assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(entryId = 999L))))
        // Usage references missing vocab
        assertInvalid(base.copy(vocabularyUsages = listOf(base.vocabularyUsages[0].copy(vocabItemId = 999L))))
        // Usage references missing entry
        assertInvalid(base.copy(vocabularyUsages = listOf(base.vocabularyUsages[0].copy(entryId = 999L))))
        // Vocab sourceEntryId references missing entry
        assertInvalid(base.copy(vocabularyItems = listOf(base.vocabularyItems[0].copy(sourceEntryId = 999L))))
        // Vocab sourceReviewId references missing review
        assertInvalid(base.copy(vocabularyItems = listOf(base.vocabularyItems[0].copy(sourceReviewId = 999L))))
        // Vocab sourceReviewId belongs to a different entry than sourceEntryId
        assertInvalid(
            base.copy(
                vocabularyItems =
                    listOf(
                        base.vocabularyItems[0].copy(sourceEntryId = 2L, sourceReviewId = 10L),
                    ),
            ),
        )
    }

    @Test
    fun rejectsMalformedEmbeddedJsonArrays() {
        val base = validDocument()
        assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(correctionsJson = "{bad"))))
        assertInvalid(base.copy(reviews = listOf(base.reviews[0].copy(vocabularyUpgradesJson = "not-array"))))
        assertInvalid(base.copy(weeklyDigests = listOf(base.weeklyDigests[0].copy(patternsJson = "{}"))))
    }

    @Test
    fun rejectsMalformedOrIncompleteMistakePatternsJson() {
        val base = validDocument()
        val validPattern =
            MistakePattern(
                title = "Articles",
                category = "Articles",
                occurrenceCount = 2,
                summary = "Watch missing definite and indefinite articles.",
                examples = listOf("buy book -> buy a book"),
                practiceSentences =
                    listOf(
                        PracticeSentence(
                            prompt = "I bought book yesterday.",
                            suggestedCorrection = "I bought a book yesterday.",
                            focusNote = "Use 'a' before singular countable nouns.",
                        ),
                    ),
            )
        val json = Json { encodeDefaults = true }
        val badPatternsPayloads =
            listOf(
                """[{"title":"Articles","count":2}]""",
                """[{"title":"Articles"}]""",
                """["not-an-object"]""",
                json.encodeToString(listOf(validPattern.copy(title = "  "))),
                json.encodeToString(listOf(validPattern.copy(category = ""))),
                json.encodeToString(listOf(validPattern.copy(summary = "\n\t"))),
                json.encodeToString(listOf(validPattern.copy(occurrenceCount = 0))),
                json.encodeToString(listOf(validPattern.copy(occurrenceCount = -3))),
                json.encodeToString(
                    listOf(
                        validPattern.copy(
                            practiceSentences = listOf(validPattern.practiceSentences.first().copy(prompt = " ")),
                        ),
                    ),
                ),
                json.encodeToString(
                    listOf(
                        validPattern.copy(
                            practiceSentences =
                                listOf(
                                    validPattern.practiceSentences.first().copy(suggestedCorrection = ""),
                                ),
                        ),
                    ),
                ),
                json.encodeToString(
                    listOf(
                        validPattern.copy(
                            practiceSentences = listOf(validPattern.practiceSentences.first().copy(focusNote = "   ")),
                        ),
                    ),
                ),
            )
        for (payload in badPatternsPayloads) {
            val mutated = base.copy(weeklyDigests = listOf(base.weeklyDigests[0].copy(patternsJson = payload)))
            val result = LocalBackupValidator.validate(mutated)
            assertTrue(
                "Expected invalid for patternsJson=$payload, got $result",
                result is BackupValidationResult.Invalid,
            )
        }
    }

    private fun assertInvalid(document: LocalBackupDocument) {
        val result = LocalBackupValidator.validate(document)
        assertTrue("Expected invalid for $document, got $result", result is BackupValidationResult.Invalid)
    }

    companion object {
        fun validDocument() =
            LocalBackupDocument(
                schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                exportedAtMillis = 1_735_000_000_000L,
                diaryEntries =
                    listOf(
                        BackupDiaryEntry(
                            id = 1L,
                            body = "Today I walked by the river and felt peaceful.",
                            wordCount = 9,
                            reviewStatus = "REVIEWED",
                            pendingReviewDepth = null,
                            createdAt = 1_734_900_000_000L,
                            updatedAt = 1_734_900_100_000L,
                        ),
                        BackupDiaryEntry(
                            id = 2L,
                            body = "I plan to practice concise writing tomorrow.",
                            wordCount = 7,
                            reviewStatus = "REVIEWED",
                            pendingReviewDepth = null,
                            createdAt = 1_734_986_400_000L,
                            updatedAt = 1_734_986_500_000L,
                        ),
                    ),
                reviews =
                    listOf(
                        BackupReview(
                            id = 10L,
                            entryId = 1L,
                            reviewedTextSnapshot = "Today I walked by the river and felt peaceful.",
                            depth = "STANDARD",
                            modelId = "gemini-3.5-flash-lite",
                            grammarBand = 6.5,
                            lexicalBand = 7.0,
                            correctionsJson = "[]",
                            vocabularyUpgradesJson = "[]",
                            naturalRewrite = "Today I strolled along the river and felt completely at ease.",
                            dailyFocus = "Use varied verbs of movement.",
                            createdAt = 1_734_900_200_000L,
                        ),
                        BackupReview(
                            id = 11L,
                            entryId = 2L,
                            reviewedTextSnapshot = "I plan to practice concise writing tomorrow.",
                            depth = "DEEPER",
                            modelId = "gemini-3-flash-preview",
                            grammarBand = 7.0,
                            lexicalBand = 7.5,
                            correctionsJson = "[]",
                            vocabularyUpgradesJson = "[]",
                            naturalRewrite = "Tomorrow I aim to write more concisely.",
                            dailyFocus = "Trim filler words.",
                            createdAt = 1_734_986_600_000L,
                        ),
                    ),
                vocabularyItems =
                    listOf(
                        BackupVocabularyItem(
                            id = 20L,
                            expression = "completely at ease",
                            normalizedExpression = "completely at ease",
                            explanation = "Relaxed and comfortable.",
                            exampleSentence = "She felt completely at ease during the interview.",
                            sourceEntryId = 1L,
                            sourceReviewId = 10L,
                            stage = "PRACTICING",
                            practiceCount = 1,
                            lastPracticedAt = 1_734_986_400_000L,
                            createdAt = 1_734_900_300_000L,
                        ),
                    ),
                vocabularyUsages =
                    listOf(
                        BackupVocabularyUsage(
                            vocabItemId = 20L,
                            entryId = 2L,
                            detectedAt = 1_734_986_600_000L,
                        ),
                    ),
                weeklyDigests =
                    listOf(
                        BackupWeeklyDigest(
                            id = 30L,
                            windowStartMillis = 1_734_400_000_000L,
                            windowEndMillis = 1_735_000_000_000L,
                            sourceEntryCount = 2,
                            sourceCorrectionCount = 3,
                            isAiGenerated = true,
                            modelId = "gemini-3.5-flash-lite",
                            patternsJson =
                                Json { encodeDefaults = true }.encodeToString(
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
                                                        prompt = "I read book yesterday.",
                                                        suggestedCorrection = "I read a book yesterday.",
                                                        focusNote = "Add indefinite article 'a'.",
                                                    ),
                                                ),
                                        ),
                                    ),
                                ),
                            createdAt = 1_735_000_000_000L,
                        ),
                    ),
                settings =
                    BackupSettings(
                        standardModelId = "gemini-3.5-flash-lite",
                        deeperModelId = "gemini-3-flash-preview",
                        reminderEnabled = true,
                        reminderHour = 21,
                        reminderMinute = 30,
                    ),
            )
    }
}
