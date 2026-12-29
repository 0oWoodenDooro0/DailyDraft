package com.dailydraft.app.data.work

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class DailyReminderWorkerTest {
    private lateinit var context: Context
    private lateinit var settingsRepository: FakeReminderSettingsRepository
    private lateinit var journalRepository: FakeJournalRepository
    private lateinit var notifier: RecordingNotifier
    private lateinit var scheduler: RecordingReminderScheduler
    private val taipeiZone = ZoneId.of("Asia/Taipei")
    private val fixedClock =
        Clock.fixed(
            Instant.parse("2026-12-29T13:00:00Z"), // 2026-12-29 21:00 Asia/Taipei
            taipeiZone,
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        settingsRepository =
            FakeReminderSettingsRepository(
                ReminderSettings(enabled = true, hour = 21, minute = 0),
            )
        journalRepository = FakeJournalRepository()
        notifier = RecordingNotifier()
        scheduler = RecordingReminderScheduler()
    }

    private fun buildWorker(clock: Clock = fixedClock): DailyReminderWorker {
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker =
                    DailyReminderWorker(
                        appContext = appContext,
                        workerParams = workerParameters,
                        reminderSettingsRepository = settingsRepository,
                        journalRepository = journalRepository,
                        notifier = notifier,
                        scheduler = scheduler,
                        clock = clock,
                    )
            }
        return TestListenableWorkerBuilder<DailyReminderWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }

    @Test
    fun disabledReminderSkipsNotificationAndDoesNotReschedule() =
        runTest {
            settingsRepository.saveReminderSettings(ReminderSettings(enabled = false, hour = 21, minute = 0))

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(0, notifier.shownCount)
            assertTrue(scheduler.scheduledTomorrow.isEmpty())
        }

    @Test
    fun enabledWithNoEntryTodayNotifiesAndSchedulesTomorrow() =
        runTest {
            // Entry from yesterday in Asia/Taipei (2026-12-28 23:00 Asia/Taipei = 2026-12-28T15:00:00Z)
            journalRepository.setEntries(
                listOf(
                    entryAt(
                        id = 1L,
                        createdAt = Instant.parse("2026-12-28T15:00:00Z").toEpochMilli(),
                        status = ReviewStatus.REVIEWED,
                    ),
                ),
            )

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(1, notifier.shownCount)
            assertEquals(listOf(ReminderSettings(enabled = true, hour = 21, minute = 0)), scheduler.scheduledTomorrow)
        }

    @Test
    fun enabledWithDraftEntryTodaySmartlySkipsNotificationAndReschedulesTomorrow() =
        runTest {
            journalRepository.setEntries(
                listOf(
                    entryAt(
                        id = 1L,
                        createdAt = Instant.parse("2026-12-29T01:00:00Z").toEpochMilli(), // 09:00 Asia/Taipei
                        status = ReviewStatus.DRAFT,
                    ),
                ),
            )

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(0, notifier.shownCount)
            assertEquals(listOf(ReminderSettings(enabled = true, hour = 21, minute = 0)), scheduler.scheduledTomorrow)
        }

    @Test
    fun enabledWithReviewedEntryTodaySmartlySkipsNotificationAndReschedulesTomorrow() =
        runTest {
            journalRepository.setEntries(
                listOf(
                    entryAt(
                        id = 2L,
                        createdAt = Instant.parse("2026-12-29T08:00:00Z").toEpochMilli(), // 16:00 Asia/Taipei
                        status = ReviewStatus.REVIEWED,
                    ),
                ),
            )

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(0, notifier.shownCount)
            assertEquals(listOf(ReminderSettings(enabled = true, hour = 21, minute = 0)), scheduler.scheduledTomorrow)
        }

    @Test
    fun usesLocalTimezoneDayBoundaryForSmartSkip() =
        runTest {
            // 2026-12-28T16:30:00Z is 2026-12-29 00:30 in Asia/Taipei (today locally, yesterday in UTC)
            journalRepository.setEntries(
                listOf(
                    entryAt(
                        id = 3L,
                        createdAt = Instant.parse("2026-12-28T16:30:00Z").toEpochMilli(),
                        status = ReviewStatus.PENDING_REVIEW,
                    ),
                ),
            )

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(0, notifier.shownCount)
            assertEquals(1, scheduler.scheduledTomorrow.size)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun notifierWithoutPermissionLogsDegradedEventAndDoesNotCrash() {
        val loggedEvents = mutableListOf<Pair<String, String>>()
        val app = context as Application
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val realNotifier =
            AndroidDailyReminderNotifier(
                context = context,
                degradedEventLogger = DegradedEventLogger { tag, message -> loggedEvents.add(tag to message) },
            )

        val shown = realNotifier.showDailyReminderNotification()

        assertFalse(shown)
        assertEquals(1, loggedEvents.size)
        val (_, message) = loggedEvents.single()
        assertTrue("Expected DEGRADED status in log: $message", message.contains("DEGRADED"))
        assertTrue(
            "Expected missing notification permission cause in log: $message",
            message.contains("post_notifications", ignoreCase = true) ||
                message.contains("permission", ignoreCase = true),
        )
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun notifierWithPermissionCreatesChannelAndPostsNotification() {
        val loggedEvents = mutableListOf<Pair<String, String>>()
        val app = context as Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(notificationManager).setNotificationsEnabled(true)
        assertTrue(NotificationManagerCompat.from(context).areNotificationsEnabled())

        val realNotifier =
            AndroidDailyReminderNotifier(
                context = context,
                degradedEventLogger = DegradedEventLogger { tag, message -> loggedEvents.add(tag to message) },
            )

        val shown = realNotifier.showDailyReminderNotification()

        assertTrue(shown)
        assertTrue(loggedEvents.isEmpty())
        val channel = notificationManager.getNotificationChannel(AndroidDailyReminderNotifier.CHANNEL_ID)
        assertNotNull(channel)
        val active = shadowOf(notificationManager).allNotifications
        assertEquals(1, active.size)
        assertEquals(AndroidDailyReminderNotifier.CHANNEL_ID, active.single().channelId)
        assertNotNull(active.single().contentIntent)
    }

    @Test
    fun schedulerEnqueuesReplacesAndCancelsUniqueWork() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)
        val realScheduler = WorkManagerDailyReminderScheduler(context, fixedClock)

        val settings = ReminderSettings(enabled = true, hour = 22, minute = 0)
        realScheduler.scheduleNext(settings)

        val first = workManager.getWorkInfosForUniqueWork(DailyReminderWorker.UNIQUE_WORK_NAME).get()
        assertEquals(1, first.size)
        assertEquals(WorkInfo.State.ENQUEUED, first.single().state)
        val firstId = first.single().id

        // Replacing schedule creates a new work request under the same unique name
        realScheduler.scheduleNext(settings.copy(hour = 23, minute = 15))
        val replaced = workManager.getWorkInfosForUniqueWork(DailyReminderWorker.UNIQUE_WORK_NAME).get()
        assertEquals(1, replaced.size)
        assertEquals(WorkInfo.State.ENQUEUED, replaced.single().state)
        assertTrue(replaced.single().id != firstId)

        realScheduler.cancel()
        val afterCancel = workManager.getWorkInfosForUniqueWork(DailyReminderWorker.UNIQUE_WORK_NAME).get()
        assertTrue(afterCancel.isEmpty() || afterCancel.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun schedulerCancelsWhenSchedulingDisabledSettings() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)
        val realScheduler = WorkManagerDailyReminderScheduler(context, fixedClock)

        realScheduler.scheduleNext(ReminderSettings(enabled = true, hour = 21, minute = 0))
        realScheduler.scheduleNext(ReminderSettings(enabled = false, hour = 21, minute = 0))

        val infos = workManager.getWorkInfosForUniqueWork(DailyReminderWorker.UNIQUE_WORK_NAME).get()
        assertTrue(infos.isEmpty() || infos.all { it.state == WorkInfo.State.CANCELLED })
    }

    private fun entryAt(
        id: Long,
        createdAt: Long,
        status: ReviewStatus,
    ) = DiaryEntry(
        id = id,
        body = "Sample diary entry $id",
        wordCount = 4,
        reviewStatus = status,
        pendingReviewDepth = null,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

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

    private class FakeJournalRepository : JournalRepository {
        private val flow = MutableStateFlow<List<DiaryEntry>>(emptyList())

        fun setEntries(entries: List<DiaryEntry>) {
            flow.value = entries
        }

        override fun observeEntries(): Flow<List<DiaryEntry>> = flow

        override fun observeEntry(entryId: Long): Flow<DiaryEntry?> = throw NotImplementedError()

        override suspend fun getEntry(entryId: Long): DiaryEntry? = flow.value.firstOrNull { it.id == entryId }

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            flow.value.filter { it.reviewStatus == status }

        override suspend fun getTodayLatestDraft(
            nowMillis: Long,
            zoneId: ZoneId,
        ): DiaryEntry? = null

        override suspend fun saveDraft(
            entryId: Long?,
            body: String,
            nowMillis: Long,
        ): DiaryEntry? = null

        override suspend fun createEntry(
            body: String,
            nowMillis: Long,
        ): DiaryEntry? = null

        override suspend fun updateReviewStatus(
            entryId: Long,
            status: ReviewStatus,
            pendingDepth: ReviewDepth?,
            updatedAt: Long,
        ) = Unit

        override suspend fun deleteEntry(entryId: Long) = Unit
    }

    private class RecordingNotifier : DailyReminderNotifier {
        var shownCount = 0

        override fun ensureChannel() = Unit

        override fun showDailyReminderNotification(): Boolean {
            shownCount++
            return true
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
}
