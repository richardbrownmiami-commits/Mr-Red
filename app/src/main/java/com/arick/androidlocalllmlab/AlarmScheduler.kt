package com.arick.androidlocalllmlab

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

object AlarmScheduler {

    private fun exactAlarmAccessError(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return "AlarmManager service is unavailable."
        if (manager.canScheduleExactAlarms()) return null
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return "Android requires Mr-Red's Alarms & reminders access. The permission screen was opened; enable it, return to Mr-Red, and retry."
    }

    fun setInAppAlarm(context: Context, hour: Int, minute: Int, message: String = "Mr-Red Alarm"): ToolResult {
        if (hour !in 0..23 || minute !in 0..59) {
            return ToolResult.Failure("Invalid time: hour must be 0-23, minute 0-59.")
        }
        exactAlarmAccessError(context)?.let { return ToolResult.Failure(it) }
        return runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                ?: return ToolResult.Failure("AlarmManager service not available.")

            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (before(Calendar.getInstance())) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            val triggerMillis = calendar.timeInMillis
            val diffMillis = triggerMillis - System.currentTimeMillis()
            val diffHours = diffMillis / (1000 * 60 * 60)
            val diffMins = (diffMillis / (1000 * 60)) % 60

            val intent = Intent(context, MrRedAlarmReceiver::class.java).apply {
                action = MrRedAlarmReceiver.ACTION_ALARM_TRIGGER
                putExtra(MrRedAlarmReceiver.EXTRA_ALARM_MESSAGE, message)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                MrRedAlarmReceiver.NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val showIntent = Intent(context, MainActivity::class.java)
            val showPending = PendingIntent.getActivity(
                context,
                0,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerMillis, showPending),
                pendingIntent
            )

            ScheduledTasksStore.recordAlarm(context, hour, minute, message, triggerMillis)

            val timeFormatted = String.format("%02d:%02d", hour, minute)
            ActivityLogger.record(context, "ALARM", "scheduled", "message=$message trigger_at=$triggerMillis local_time=$timeFormatted")
            val inTimeStr = if (diffHours > 0) "${diffHours}h ${diffMins}m" else "${diffMins}m"
            ToolResult.Success("Alarm set in Mr-Red for $timeFormatted (rings in $inTimeStr) with audio and spoken announcement.")
        }.getOrElse {
            ToolResult.Failure("Failed to schedule alarm: ${it.message ?: "error"}")
        }
    }

    fun dismissAlarm(context: Context): ToolResult {
        MrRedAlarmReceiver.stopRingtone(context)
        ScheduledTasksStore.clearAlarms(context)
        ActivityLogger.record(context, "ALARM", "dismiss_requested", "Active alarm sound stopped and scheduled alarm records cleared")
        return ToolResult.Success("Alarm dismissed and sound stopped.")
    }

    fun scheduleReminder(
        context: Context,
        message: String,
        intervalMinutes: Long,
        recurring: Boolean
    ): ToolResult {
        if (message.isBlank()) return ToolResult.Failure("Reminder message cannot be empty.")
        return runCatching {
            val cleanTag = "reminder_" + message.lowercase().filter { it.isLetterOrDigit() }.take(20)

            if (recurring) {
                val wm = WorkManager.getInstance(context)
                val data = Data.Builder()
                    .putString(MrRedReminderWorker.KEY_TITLE, "⏰ Mr-Red Reminder")
                    .putString(MrRedReminderWorker.KEY_MESSAGE, message)
                    .build()

                val effectiveMinutes = intervalMinutes.coerceAtLeast(15)
                val request = PeriodicWorkRequestBuilder<MrRedReminderWorker>(
                    effectiveMinutes,
                    TimeUnit.MINUTES
                )
                    .setInputData(data)
                    .addTag("mr_red_reminder")
                    .addTag(cleanTag)
                    .build()

                wm.enqueueUniquePeriodicWork(
                    cleanTag,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )

                val note = if (intervalMinutes < 15) " (adjusted to Android WorkManager 15-min minimum)" else ""
                val intervalDisplay = if (effectiveMinutes >= 60 && effectiveMinutes % 60 == 0L) {
                    "${effectiveMinutes / 60} hour(s)"
                } else {
                    "$effectiveMinutes minutes"
                }

                ScheduledTasksStore.recordReminder(
                    context = context,
                    id = cleanTag,
                    message = message,
                    scheduleDisplay = "Every $intervalDisplay$note",
                    recurring = true,
                    targetMillis = System.currentTimeMillis() + (effectiveMinutes * 60 * 1000)
                )

                ActivityLogger.record(context, "REMINDER", "scheduled", "id=$cleanTag message=$message recurring=true interval_minutes=$effectiveMinutes")
                ToolResult.Success("Recurring reminder set: '$message' every $intervalDisplay$note with audible alarm and voice announcement.")
            } else {
                val delayMinutes = intervalMinutes.coerceAtLeast(1)
                val triggerMillis = System.currentTimeMillis() + (delayMinutes * 60 * 1000)

                // Exact alarms require special app access on Android 12+.
                exactAlarmAccessError(context)?.let { return ToolResult.Failure(it) }
                // Schedule via exact AlarmClock so it triggers precisely and speaks out loud even in Doze mode
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                if (am != null) {
                    val intent = Intent(context, MrRedAlarmReceiver::class.java).apply {
                        action = MrRedAlarmReceiver.ACTION_REMINDER_TRIGGER
                        putExtra(MrRedAlarmReceiver.EXTRA_ALARM_MESSAGE, message)
                    }
                    val pendingIntent = PendingIntent.getBroadcast(
                        context,
                        cleanTag.hashCode(),
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val showIntent = Intent(context, MainActivity::class.java)
                    val showPending = PendingIntent.getActivity(
                        context,
                        0,
                        showIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    am.setAlarmClock(
                        AlarmManager.AlarmClockInfo(triggerMillis, showPending),
                        pendingIntent
                    )
                }

                val delayDisplay = if (delayMinutes >= 60 && delayMinutes % 60 == 0L) {
                    "${delayMinutes / 60} hour(s)"
                } else {
                    "$delayMinutes minute(s)"
                }

                ScheduledTasksStore.recordReminder(
                    context = context,
                    id = cleanTag,
                    message = message,
                    scheduleDisplay = "In $delayDisplay",
                    recurring = false,
                    targetMillis = triggerMillis
                )

                ActivityLogger.record(context, "REMINDER", "scheduled", "id=$cleanTag message=$message recurring=false trigger_at=$triggerMillis")
                ToolResult.Success("Reminder scheduled: '$message' in $delayDisplay with audio ringtone and voice announcement.")
            }
        }.getOrElse {
            ToolResult.Failure("Failed to schedule reminder: ${it.message ?: "error"}")
        }
    }

    fun cancelSingleReminder(context: Context, id: String): ToolResult {
        return runCatching {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(id)
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val intent = Intent(context, MrRedAlarmReceiver::class.java).apply {
                action = MrRedAlarmReceiver.ACTION_REMINDER_TRIGGER
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                id.hashCode(),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                am?.cancel(pendingIntent)
                pendingIntent.cancel()
            }
            ScheduledTasksStore.removeReminder(context, id)
            ActivityLogger.record(context, "REMINDER", "cancelled", "id=$id")
            ToolResult.Success("Reminder cancelled.")
        }.getOrElse {
            ToolResult.Failure("Failed to cancel reminder: ${it.message ?: "error"}")
        }
    }

    fun cancelReminders(context: Context): ToolResult {
        return runCatching {
            val wm = WorkManager.getInstance(context)
            wm.cancelAllWorkByTag("mr_red_reminder")
            MrRedAlarmReceiver.stopRingtone(context)
            ScheduledTasksStore.clearReminders(context)
            ActivityLogger.record(context, "REMINDER", "all_cancelled", "All scheduled reminders cancelled")
            ToolResult.Success("All Mr-Red reminders have been cancelled.")
        }.getOrElse {
            ToolResult.Failure("Failed to cancel reminders: ${it.message ?: "error"}")
        }
    }
}
