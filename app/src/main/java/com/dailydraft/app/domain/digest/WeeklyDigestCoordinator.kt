package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.latestReviewByEntryId
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.WeeklyDigestRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.ZoneId

sealed interface DigestGenerationResult {
    data object EmptyWindow : DigestGenerationResult

    data class Generated(
        val digest: WeeklyMistakeDigest,
    ) : DigestGenerationResult

    data class DegradedFallback(
        val digest: WeeklyMistakeDigest,
        val error: ReviewAiError,
    ) : DigestGenerationResult
}

class WeeklyDigestCoordinator(
    private val journalRepository: JournalRepository,
    private val reviewRepository: ReviewRepository,
    private val weeklyDigestRepository: WeeklyDigestRepository,
    private val digestAiClient: DigestAiClient,
    private val degradedEventLogger: DegradedEventLogger,
    private val clock: Clock,
    private val zoneId: ZoneId,
) {
    suspend fun generateWeeklyDigest(): DigestGenerationResult {
        val (windowStartMillis, windowEndMillis) = rollingWindowBounds()
        val entries = journalRepository.observeEntries().first()
        val reviews = reviewRepository.observeAllReviews().first()
        val collected = collectWindowCorrections(entries, reviews, windowStartMillis, windowEndMillis)

        if (collected.corrections.isEmpty()) {
            return DigestGenerationResult.EmptyWindow
        }

        val (aiResult, caughtExceptionType) =
            requestAiDigest(collected.corrections, windowStartMillis, windowEndMillis)

        return when (aiResult) {
            is DigestAiResult.Success -> {
                val digest =
                    WeeklyMistakeDigest(
                        id = 0L,
                        windowStartMillis = windowStartMillis,
                        windowEndMillis = windowEndMillis,
                        sourceEntryCount = collected.sourceEntryCount,
                        sourceCorrectionCount = collected.corrections.size,
                        isAiGenerated = true,
                        modelId = aiResult.payload.modelId,
                        patterns = aiResult.payload.patterns,
                        createdAt = windowEndMillis,
                    )
                DigestGenerationResult.Generated(weeklyDigestRepository.saveDigest(digest))
            }

            is DigestAiResult.Failure -> {
                val error = aiResult.error
                val exceptionSuffix = caughtExceptionType?.let { " exception=$it" }.orEmpty()
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=DEGRADED event=weekly_digest_fallback cause=${errorCauseTag(error)}$exceptionSuffix " +
                        "corrections=${collected.corrections.size} entries=${collected.sourceEntryCount}",
                )
                val fallback =
                    LocalDigestFallbackBuilder.build(
                        corrections = collected.corrections,
                        windowStartMillis = windowStartMillis,
                        windowEndMillis = windowEndMillis,
                        sourceEntryCount = collected.sourceEntryCount,
                        createdAt = windowEndMillis,
                    )
                DigestGenerationResult.DegradedFallback(
                    digest = weeklyDigestRepository.saveDigest(fallback),
                    error = error,
                )
            }
        }
    }

    private fun rollingWindowBounds(): Pair<Long, Long> {
        val nowInstant = clock.instant()
        val windowEndMillis = nowInstant.toEpochMilli()
        val windowStartMillis =
            nowInstant
                .atZone(zoneId)
                .toLocalDate()
                .minusDays(ROLLING_DAYS_OFFSET)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
        return windowStartMillis to windowEndMillis
    }

    private fun collectWindowCorrections(
        entries: List<DiaryEntry>,
        reviews: List<Review>,
        windowStartMillis: Long,
        windowEndMillis: Long,
    ): WindowCorrections {
        val latestReviewByEntryId = reviews.latestReviewByEntryId()
        val windowEntries =
            entries
                .filter { it.createdAt in windowStartMillis..windowEndMillis }
                .sortedWith(compareBy<DiaryEntry> { it.createdAt }.thenBy { it.id })

        val corrections = mutableListOf<GrammarCorrection>()
        var sourceEntryCount = 0
        for (entry in windowEntries) {
            val latestReview = latestReviewByEntryId[entry.id] ?: continue
            if (latestReview.corrections.isNotEmpty()) {
                sourceEntryCount += 1
                corrections.addAll(latestReview.corrections)
            }
        }
        return WindowCorrections(sourceEntryCount = sourceEntryCount, corrections = corrections)
    }

    // Intentional AI fallback boundary: CancellationException is rethrown and fatal Errors propagate,
    // while unexpected failures degrade to a local digest and capture only the exception class name.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun requestAiDigest(
        corrections: List<GrammarCorrection>,
        windowStartMillis: Long,
        windowEndMillis: Long,
    ): Pair<DigestAiResult, String?> =
        try {
            digestAiClient.generateDigest(
                corrections = corrections,
                windowStartMillis = windowStartMillis,
                windowEndMillis = windowEndMillis,
            ) to null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val exceptionType = e::class.simpleName ?: "Exception"
            DigestAiResult.Failure(
                ReviewAiError.UnknownError(
                    detail = "Unexpected error during digest generation",
                    transient = true,
                ),
            ) to exceptionType
        }

    private data class WindowCorrections(
        val sourceEntryCount: Int,
        val corrections: List<GrammarCorrection>,
    )

    private fun errorCauseTag(error: ReviewAiError): String =
        when (error) {
            ReviewAiError.MissingApiKey -> "missing_api_key"
            ReviewAiError.InvalidApiKey -> "auth_error"
            is ReviewAiError.InvalidModel -> "invalid_model"
            ReviewAiError.QuotaExceeded -> "rate_limited"
            ReviewAiError.ServiceUnavailable -> "server_error"
            ReviewAiError.NetworkTimeout -> "network_timeout"
            ReviewAiError.Offline -> "offline"
            is ReviewAiError.MalformedResponse -> "parse_error"
            is ReviewAiError.UnknownError -> "unknown_error"
        }

    companion object {
        private const val LOG_TAG = "WeeklyDigest"
        private const val ROLLING_DAYS_OFFSET = 6L
    }
}
