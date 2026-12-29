package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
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
        val nowInstant = clock.instant()
        val windowEndMillis = nowInstant.toEpochMilli()
        val today = nowInstant.atZone(zoneId).toLocalDate()
        val windowStartMillis =
            today
                .minusDays(ROLLING_DAYS_OFFSET)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()

        val entries = journalRepository.observeEntries().first()
        val reviews = reviewRepository.observeAllReviews().first()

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

        if (corrections.isEmpty()) {
            return DigestGenerationResult.EmptyWindow
        }

        var caughtExceptionType: String? = null
        val aiResult =
            try {
                digestAiClient.generateDigest(
                    corrections = corrections,
                    windowStartMillis = windowStartMillis,
                    windowEndMillis = windowEndMillis,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                caughtExceptionType = e::class.simpleName ?: "Exception"
                DigestAiResult.Failure(
                    ReviewAiError.UnknownError(
                        detail = "Unexpected error during digest generation",
                        transient = true,
                    ),
                )
            }

        return when (aiResult) {
            is DigestAiResult.Success -> {
                val digest =
                    WeeklyMistakeDigest(
                        id = 0L,
                        windowStartMillis = windowStartMillis,
                        windowEndMillis = windowEndMillis,
                        sourceEntryCount = sourceEntryCount,
                        sourceCorrectionCount = corrections.size,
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
                        "corrections=${corrections.size} entries=$sourceEntryCount",
                )
                val fallback =
                    LocalDigestFallbackBuilder.build(
                        corrections = corrections,
                        windowStartMillis = windowStartMillis,
                        windowEndMillis = windowEndMillis,
                        sourceEntryCount = sourceEntryCount,
                        createdAt = windowEndMillis,
                    )
                DigestGenerationResult.DegradedFallback(
                    digest = weeklyDigestRepository.saveDigest(fallback),
                    error = error,
                )
            }
        }
    }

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
