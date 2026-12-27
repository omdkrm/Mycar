package com.mycar.app.data.util

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mycar.app.MyCarApplication
import com.mycar.app.data.repository.ReminderStatus
import java.util.concurrent.TimeUnit

enum class AppNotificationFrequency(
    val titlePersian: String,
    val intervalDays: Long?
) {
    DAILY("روزانه", 1),
    WEEKLY("هفتگی", 7),
    FIFTEEN_DAYS("۱۵ روز یک‌بار", 15),
    DISABLED("غیرفعال", null);

    companion object {
        fun fromStoredValue(value: String?): AppNotificationFrequency =
            entries.firstOrNull { it.name == value } ?: DAILY
    }
}

/**
 * Persists and schedules the app-wide maintenance reminder check.
 * WorkManager performs periodic work at an OS-selected time within the selected interval.
 */
object AppReminderScheduler {
    private const val PREFERENCES_NAME = "mycar_notification_preferences"
    private const val FREQUENCY_KEY = "notification_frequency"
    private const val UNIQUE_WORK_NAME = "mycar_maintenance_reminders"

    fun getFrequency(context: Context): AppNotificationFrequency =
        AppNotificationFrequency.fromStoredValue(
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .getString(FREQUENCY_KEY, AppNotificationFrequency.DAILY.name)
        )

    fun schedule(context: Context, frequency: AppNotificationFrequency) {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(FREQUENCY_KEY, frequency.name)
            .apply()

        val workManager = WorkManager.getInstance(context)
        if (frequency == AppNotificationFrequency.DISABLED) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        ReminderNotificationHelper.createNotificationChannel(context)
        val request = PeriodicWorkRequestBuilder<ReminderNotificationWorker>(
            requireNotNull(frequency.intervalDays),
            TimeUnit.DAYS
        ).build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

class ReminderNotificationWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val repository = (applicationContext as MyCarApplication).repository
            repository.getAllVehiclesList().forEach { vehicle ->
                repository.calculateReminders(vehicle)
                    .filter { it.status != ReminderStatus.HEALTHY }
                    .forEach { item ->
                        ReminderNotificationHelper.showReminderNotification(
                            applicationContext,
                            item,
                            item.schedule.id.hashCode()
                        )
                    }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
