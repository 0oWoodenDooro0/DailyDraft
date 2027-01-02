package com.dailydraft.app.data.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dailydraft.app.MainActivity
import com.dailydraft.app.R
import com.dailydraft.app.domain.review.DegradedEventLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

interface DailyReminderNotifier {
    fun ensureChannel()

    fun showDailyReminderNotification(): Boolean
}

class AndroidDailyReminderNotifier
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val degradedEventLogger: DegradedEventLogger,
    ) : DailyReminderNotifier {
        override fun ensureChannel() {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = CHANNEL_DESCRIPTION
                }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }

        override fun showDailyReminderNotification(): Boolean {
            ensureChannel()

            if (!hasPostNotificationsPermission(context)) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=DEGRADED event=daily_reminder_notification cause=missing_post_notifications_permission",
                )
                return false
            }

            val notificationManagerCompat = NotificationManagerCompat.from(context)
            if (!notificationManagerCompat.areNotificationsEnabled()) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=DEGRADED event=daily_reminder_notification cause=notifications_disabled",
                )
                return false
            }

            val launchIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            val pendingIntent =
                PendingIntent.getActivity(
                    context,
                    PENDING_INTENT_REQUEST_CODE,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle(NOTIFICATION_TITLE)
                    .setContentText(NOTIFICATION_BODY)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .build()

            return try {
                notificationManagerCompat.notify(NOTIFICATION_ID, notification)
                true
            } catch (_: SecurityException) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=DEGRADED event=daily_reminder_notification cause=missing_post_notifications_permission",
                )
                false
            }
        }

        companion object {
            const val CHANNEL_ID: String = "daily_writing_reminder"
            const val NOTIFICATION_ID: Int = 1001
            private const val PENDING_INTENT_REQUEST_CODE: Int = 1001
            private const val CHANNEL_NAME: String = "Daily IELTS quiz reminders"
            private const val CHANNEL_DESCRIPTION: String =
                "Reminds you to complete today's IELTS quiz if you haven't finished yet."
            private const val NOTIFICATION_TITLE: String = "Time for today's IELTS quiz"
            private const val NOTIFICATION_BODY: String =
                "Complete your 10 questions and translation practice to keep your streak going."
            private const val LOG_TAG: String = "DailyReminder"
        }
    }

fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return true
    }
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
}
