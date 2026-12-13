package com.anhemmadrid.hydratracker

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.anhemmadrid.hydratracker.data.Prefs
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

const val EXTRA_OPEN_REMINDER = "open_reminder"
private const val CHANNEL = "water_reminder"

/**
 * Exact wake-up when the system allows it (USE_EXACT_ALARM on 13+, SCHEDULE_EXACT_ALARM before), otherwise the
 * inexact idle alarm, which Android may deliver minutes late.
 */
fun AlarmManager.wakeAt(at: Long, pi: PendingIntent) =
    if (Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()) setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    else setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)

object Reminders {
    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Schedules the next daily reminder at "HH:MM", or cancels when empty. */
    fun schedule(context: Context, time: String) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        alarms.cancel(alarmIntent(context))
        if (!validTime(time)) return
        val at = LocalTime.parse(time)
        var next = LocalDateTime.now().with(at).withSecond(0).withNano(0)
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1)
        val millis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.wakeAt(millis, alarmIntent(context))
    }

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notify(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Nhắc uống nước", NotificationManager.IMPORTANCE_HIGH))
        if (!canNotify(context)) return
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_REMINDER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Đến giờ uống nước")
            .setContentText("Chạm để mở lời nhắc và ghi số ly.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1, n)
        } catch (_: SecurityException) { // permission revoked between check and post
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.notify(context)
        Reminders.schedule(context, Prefs(context).load().reminderTime) // next day
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Reminders.schedule(context, Prefs(context).load().reminderTime)
        // Family reminder alarms are lost on reboot: the next pull reschedules them.
        val family = com.anhemmadrid.hydratracker.family.FamilyReminders
        if (family.isSharing(context)) family.startBackground(context, force = true) // alarms are cleared by a reboot
    }
}
