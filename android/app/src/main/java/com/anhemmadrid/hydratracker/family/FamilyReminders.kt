package com.anhemmadrid.hydratracker.family

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.anhemmadrid.hydratracker.MainActivity
import com.anhemmadrid.hydratracker.R
import com.anhemmadrid.hydratracker.Reminders
import com.anhemmadrid.hydratracker.data.Prefs
import com.anhemmadrid.hydratracker.wakeAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Mốc 3: a one-time reminder written by a family member. */
data class FamilyReminder(val id: String, val sender: String, val message: String, val due: Long, val state: String)

const val EXTRA_FAMILY_REMINDER = "family_reminder_id"
private const val CHANNEL = "family_reminder"
private const val EXTRA_SENDER = "sender"
private const val EXTRA_MESSAGE = "message"

/**
 * No push service: the owner's phone pulls its reminders (app open: every refresh; closed: every ~5 min)
 * and schedules a local alarm per reminder. "Gửi ngay" therefore arrives at once while the app is open and
 * within ~5 min when it is closed.
 */
object FamilyReminders {
    private fun store(context: Context) = context.getSharedPreferences("hydra_family_reminders", Context.MODE_PRIVATE)

    /** Fetches reminders, (re)schedules local alarms, cancels the ones withdrawn. Returns the list for the UI. */
    /** Remembers a reminder as opened until the server confirms it (the call can fail while the phone is asleep). */
    fun markOpened(context: Context, id: String) = update(context, "opened") { it + id }

    /** All read-modify-writes of the id sets go through here: app and background pulls run in parallel. */
    private fun update(context: Context, key: String, change: (Set<String>) -> Set<String>): Set<String> = synchronized(this) {
        val sp = store(context)
        val next = change(sp.getStringSet(key, emptySet())!!.toSet())
        sp.edit(commit = true) { putStringSet(key, next) }
        next
    }

    private fun read(context: Context, key: String): Set<String> = synchronized(this) { store(context).getStringSet(key, emptySet())!!.toSet() }

    suspend fun pull(context: Context, api: FamilyApi): List<FamilyReminder> {
        for (id in read(context, "opened")) {
            api.rpc("open_reminder", JSONObject().put("reminder_id", id))
            update(context, "opened") { it - id }
        }
        val o = api.rpc("my_reminders") as JSONObject
        val skew = o.getLong("serverTime") - System.currentTimeMillis()
        val arr = o.getJSONArray("reminders")
        val openedLocally = read(context, "opened") // opened on this phone but not confirmed yet
        val list = (0 until arr.length()).map {
            val r = arr.getJSONObject(it)
            val id = r.getString("id")
            FamilyReminder(id, r.getString("sender"), r.getString("message"), r.getLong("due"), if (id in openedLocally) "opened" else r.getString("state"))
        }
        val pending = list.filter { it.state == "scheduled" }
        for (r in pending) {
            if (r.id in read(context, "shown")) continue
            val localDue = r.due - skew
            if (localDue <= System.currentTimeMillis()) show(context, r.id, r.sender, r.message)
            else schedule(context, r, localDue)
        }
        val pendingIds = pending.map { it.id }.toSet()
        val live = list.map { it.id }.toSet()
        val known = read(context, "scheduled") + read(context, "shown")
        // Withdrawn (cancelled, link ended, permission off) or opened: drop alarm and any notification still showing.
        for (id in known - pendingIds) cancel(context, id)
        val shownNow = update(context, "shown") { it.intersect(live) } // forget ids the server no longer returns
        update(context, "scheduled") { pendingIds - shownNow }
        return list
    }

    private fun intent(context: Context, id: String, sender: String = "", message: String = "") = PendingIntent.getBroadcast(
        context, id.hashCode(),
        Intent(context, FamilyReminderReceiver::class.java).setAction(id)
            .putExtra(EXTRA_FAMILY_REMINDER, id).putExtra(EXTRA_SENDER, sender).putExtra(EXTRA_MESSAGE, message),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun schedule(context: Context, r: FamilyReminder, at: Long) {
        context.getSystemService(AlarmManager::class.java).wakeAt(at, intent(context, r.id, r.sender, r.message))
    }

    private fun cancel(context: Context, id: String) {
        context.getSystemService(AlarmManager::class.java).cancel(intent(context, id))
        NotificationManagerCompat.from(context).cancel(id, 2)
    }

    /** Posts the notification once per reminder id. */
    fun show(context: Context, id: String, sender: String, message: String) {
        var first = false
        update(context, "shown") { if (id in it) it else { first = true; it + id } }
        if (!first) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lời nhắc từ người nhà", NotificationManager.IMPORTANCE_HIGH))
        if (!Reminders.canNotify(context)) return // still visible as a banner on Hôm nay
        val open = PendingIntent.getActivity(
            context, id.hashCode(),
            Intent(context, MainActivity::class.java).setAction(id).putExtra(EXTRA_FAMILY_REMINDER, id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Lời nhắc từ $sender")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, 2, n)
        } catch (_: SecurityException) {
        }
    }

    fun dismiss(context: Context, id: String) = NotificationManagerCompat.from(context).cancel(id, 2)

    private fun pullIntent(context: Context) = PendingIntent.getBroadcast(
        context, 7, Intent(context, FamilyPullReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Remembered so BootReceiver only restarts the pull on a phone that shares with family. */
    fun isSharing(context: Context) = store(context).getBoolean("sharing", false)

    fun stopBackground(context: Context) {
        if (!isSharing(context)) return
        store(context).edit { putBoolean("sharing", false) }
        context.getSystemService(AlarmManager::class.java).cancel(pullIntent(context))
    }

    /** Background pull every ~5 min while this phone shares with family. */
    fun startBackground(context: Context, force: Boolean = false) {
        if (isSharing(context) && !force) return
        store(context).edit { putBoolean("sharing", true) }
        scheduleNextPull(context)
    }

    // One-shot alarm re-armed by each pull: inexact alarms may slip by most of their interval.
    // Doze still throttles allow-while-idle alarms to about one per 9 min.
    fun scheduleNextPull(context: Context) {
        context.getSystemService(AlarmManager::class.java).wakeAt(System.currentTimeMillis() + PULL_EVERY_MS, pullIntent(context))
    }

    private const val PULL_EVERY_MS = 5 * 60_000L
}

class FamilyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_FAMILY_REMINDER) ?: return
        FamilyReminders.show(context, id, intent.getStringExtra(EXTRA_SENDER) ?: "người nhà", intent.getStringExtra(EXTRA_MESSAGE) ?: "")
    }
}

class FamilyPullReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!FamilyReminders.isSharing(context)) return
        FamilyReminders.scheduleNextPull(context)
        val prefs = Prefs(context)
        if (prefs.accessToken == null) return
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // A background broadcast gets ~60 s; stop early so prefs writes are never cut off.
                kotlinx.coroutines.withTimeout(45_000) { FamilyReminders.pull(context.applicationContext, FamilyApi(prefs)) }
            } catch (_: Exception) { // offline or session ended: try again next round
            } finally {
                result.finish()
            }
        }
    }
}
