package com.voicey.voicey

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

internal data class Reminder(val id: String, val task: String, val dateTime: LocalDateTime, val complete: Boolean = false) {
    val epoch: Long get() = dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun payload() = mapOf("id" to id, "task" to task, "date" to dateTime.toLocalDate().toString(),
        "time" to dateTime.toLocalTime().toString(), "epoch" to epoch, "complete" to complete)
}

internal class ReminderStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("voicey_reminders", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    fun list(): List<Reminder> {
        val rows = JSONArray(prefs.getString("items", "[]"))
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            Reminder(row.getString("id"), row.getString("task"),
                LocalDateTime.parse(row.getString("date") + "T" + row.getString("time")), row.getBoolean("complete"))
        }.sortedBy { it.epoch }
    }

    private fun persist(rows: List<Reminder>) {
        val json = JSONArray()
        rows.forEach { json.put(JSONObject(it.payload())) }
        check(prefs.edit().putString("items", json.toString()).commit()) { "Could not save reminders." }
    }

    fun canNotify(): Boolean {
        channel()
        return notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    }

    fun save(id: String?, task: String, date: String, time: String): Reminder {
        require(task.isNotBlank() && task.length <= 300) { "Enter a task of up to 300 characters." }
        val dateTime = LocalDateTime.parse(date + "T" + time)
        require(ZoneId.systemDefault().rules.getValidOffsets(dateTime).size == 1) { "Choose an unambiguous local time." }
        val rows = list()
        val existing = id?.let { value -> rows.firstOrNull { it.id == value } }
        require(id == null || existing != null) { "This reminder no longer exists." }
        val reminder = Reminder(id ?: UUID.randomUUID().toString(), task.trim(), dateTime, existing?.complete ?: false)
        require(reminder.complete || reminder.epoch > System.currentTimeMillis()) { "Choose a future time." }
        persist(rows.filterNot { it.id == reminder.id } + reminder)
        cancel(reminder.id)
        schedule(reminder)
        return reminder
    }

    fun action(id: String, action: String) {
        val rows = list()
        val reminder = rows.firstOrNull { it.id == id } ?: return
        if (action == "snooze" && reminder.complete) return
        when (action) {
            "delete" -> persist(rows.filterNot { it.id == id })
            "done" -> persist(rows.map { if (it.id == id) it.copy(complete = true) else it })
            "snooze" -> {
                val next = reminder.copy(dateTime = LocalDateTime.now().plusMinutes(10).withSecond(0).withNano(0))
                persist(rows.map { if (it.id == id) next else it })
                cancel(id)
                schedule(next)
                return
            }
            else -> return
        }
        cancel(id)
    }

    fun deleteAll() {
        val rows = list()
        persist(emptyList())
        rows.forEach { cancel(it.id) }
    }

    fun ensureUpcoming() = list().forEach(::schedule)

    fun reschedule() = list().forEach {
        alarms.cancel(operation(it.id, "alarm"))
        schedule(it)
    }

    private fun schedule(reminder: Reminder) {
        if (!reminder.complete && reminder.epoch > System.currentTimeMillis()) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.epoch, operation(reminder.id, "alarm"))
        }
    }

    private fun cancel(id: String) {
        alarms.cancel(operation(id, "alarm"))
        notifications.cancel(id, 1)
    }

    private fun operation(id: String, action: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(action)
            .setData(Uri.parse("voicey://reminder/$id"))
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun open(id: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction("com.voicey.voicey.EDIT_REMINDER")
            .setData(Uri.parse("voicey://reminder/$id"))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun channel() {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun notify(id: String) {
        val item = list().firstOrNull { it.id == id } ?: return
        if (item.complete || item.epoch > System.currentTimeMillis() || !canNotify()) return
        val note = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_voice)
            .setContentTitle("Voicey reminder")
            .setContentText(item.task)
            .setStyle(Notification.BigTextStyle().bigText(item.task))
            .setContentIntent(open(id))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
        for ((action, label) in listOf("done" to "Done", "snooze" to "Snooze 10 min", "edit" to "Edit")) {
            note.addAction(Notification.Action.Builder(null, label,
                if (action == "edit") open(id) else operation(id, action)).build())
        }
        notifications.notify(id, 1, note.build())
    }

    companion object { const val CHANNEL = "voicey_reminders" }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment ?: return
        val store = ReminderStore(context)
        when (intent.action) {
            "alarm" -> store.notify(id)
            "done", "snooze", "delete" -> store.action(id, intent.action.orEmpty())
        }
    }
}

class ReminderRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED)) ReminderStore(context).reschedule()
    }
}

