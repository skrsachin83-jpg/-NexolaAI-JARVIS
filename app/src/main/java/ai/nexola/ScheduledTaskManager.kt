package ai.nexola

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NexulaScheduledTask(
    val id: String,
    val title: String,
    val triggerAt: Long,
    val whatsappText: String = ""
)

object ScheduledTaskManager {
    private const val PREFS = "nexolaai"
    private const val KEY = "scheduled_tasks_v1"
    private const val CHANNEL = "nexula_scheduled_tasks"
    private const val EXTRA_ID = "task_id"
    private const val EXTRA_TEXT = "whatsapp_text"

    fun all(context: Context): List<NexulaScheduledTask> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                NexulaScheduledTask(
                    o.optString("id"), o.optString("title"),
                    o.optLong("triggerAt"), o.optString("whatsappText")
                ).takeIf { it.id.isNotBlank() && it.triggerAt > 0 }
            }.sortedBy { it.triggerAt }
        } catch (_: Exception) { emptyList() }
    }

    private fun save(context: Context, tasks: List<NexulaScheduledTask>) {
        val array = JSONArray()
        tasks.forEach { task ->
            array.put(JSONObject()
                .put("id", task.id)
                .put("title", task.title)
                .put("triggerAt", task.triggerAt)
                .put("whatsappText", task.whatsappText))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun schedule(context: Context, title: String, triggerAt: Long, whatsappText: String = ""): NexulaScheduledTask {
        val task = NexulaScheduledTask(
            java.util.UUID.randomUUID().toString(), title, triggerAt, whatsappText
        )
        val tasks = all(context).toMutableList()
        tasks.add(task)
        save(context, tasks)
        scheduleAlarm(context, task)
        return task
    }

    fun rescheduleAll(context: Context) { all(context).forEach { scheduleAlarm(context, it) } }

    fun cancel(context: Context, id: String) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduledTaskReceiver::class.java).putExtra(EXTRA_ID, id)
        val pending = PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.cancel(pending)
        save(context, all(context).filterNot { it.id == id })
    }

    private fun scheduleAlarm(context: Context, task: NexulaScheduledTask) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduledTaskReceiver::class.java)
            .putExtra(EXTRA_ID, task.id)
        val pending = PendingIntent.getBroadcast(
            context, task.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarm.canScheduleExactAlarms()) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.triggerAt, pending)
        } else {
            // No special exact-alarm access required. Android may defer this during Doze.
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.triggerAt, pending)
        }
    }

    internal fun deliver(context: Context, id: String) {
        val task = all(context).firstOrNull { it.id == id } ?: return
        // Remove from the pending queue before showing the due notification.
        save(context, all(context).filterNot { it.id == id })
        postDueNotification(context, task)
    }

    private fun postDueNotification(context: Context, task: NexulaScheduledTask) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Nexula scheduled tasks", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val openApp = launch?.let {
            PendingIntent.getActivity(context, task.id.hashCode(), it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        val builder = Notification.Builder(context, CHANNEL)
        builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Nexula • Scheduled task")
            .setContentText(task.title)
            .setStyle(Notification.BigTextStyle().bigText(
                if (task.whatsappText.isBlank()) task.title else task.title + "\nMessage: " + task.whatsappText
            ))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
        if (task.whatsappText.isNotBlank()) {
            val whatsapp = Intent(Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/?text=" + Uri.encode(task.whatsappText)))
                .setPackage("com.whatsapp")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val whatsappPending = PendingIntent.getActivity(
                context, task.id.hashCode() + 1, whatsapp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_send),
                "Open WhatsApp", whatsappPending
            ).build())
        }
        if (openApp != null) builder.setContentIntent(openApp)
        manager.notify(task.id.hashCode(), builder.build())
    }

    fun formatTime(timestamp: Long): String =
        SimpleDateFormat("EEE, dd MMM • hh:mm a", Locale.getDefault()).format(Date(timestamp))
}

class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra("task_id") ?: return
        ScheduledTaskManager.deliver(context, id)
    }
}


class ScheduledTaskBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED ||
            intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ScheduledTaskManager.rescheduleAll(context)
        }
    }
}
