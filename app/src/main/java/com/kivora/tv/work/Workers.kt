package com.kivora.tv.work

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.kivora.tv.MainActivity
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.RecordingEntity
import com.kivora.tv.data.db.ReminderEntity
import com.kivora.tv.player.RecordingService
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = ServiceLocator.repo
        val hours = ServiceLocator.prefs.autoUpdateHours.value
        val now = System.currentTimeMillis()
        ServiceLocator.db.playlists().enabled().forEach { p ->
            if (now - p.lastUpdated >= (hours * 3_600_000L - 600_000L)) repo.refreshAndWait(p.id, blocking = false)
        }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context, hours: Int) {
            val wm = WorkManager.getInstance(ctx)
            // Background refresh while the TV sleeps proved risky (servers answer badly at night). Kept disabled: see Repo.guard().
            if (hours <= 0 || true) { wm.cancelUniqueWork("kivora-update"); return }
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(maxOf(hours, 1).toLong().coerceAtLeast(1), TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            wm.enqueueUniquePeriodicWork("kivora-update", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Reminders.rescheduleAll(ctx)
                if (ServiceLocator.prefs.bootStart.value) {
                    ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            } finally { pending.finish() }
        }
    }
}

/** Alarm entry point for both programme reminders and scheduled recordings. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0)
        when (intent.getStringExtra("type")) {
            "reminder" -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        val r = ServiceLocator.db.user().reminder(id) ?: return@launch
                        val open = PendingIntent.getActivity(ctx, id.toInt(), Intent(ctx, MainActivity::class.java).putExtra("channelKey", r.channelKey), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        val n = NotificationCompat.Builder(ctx, "reminders").setSmallIcon(R.drawable.ic_launcher_foreground)
                            .setContentTitle(r.title).setContentText(r.channelName).setContentIntent(open).setAutoCancel(true).build()
                        ctx.getSystemService(NotificationManager::class.java).notify(("rem$id").hashCode(), n)
                        ServiceLocator.db.user().deleteReminder(id)
                    } finally { pending.finish() }
                }
            }
            "record" -> try { ctx.startForegroundService(RecordingService.intent(ctx, id)) } catch (_: Exception) {}
        }
    }
}

object Reminders {
    private fun pi(ctx: Context, type: String, id: Long) = PendingIntent.getBroadcast(
        ctx, (type.hashCode() + id).toInt(), Intent(ctx, AlarmReceiver::class.java).putExtra("type", type).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(ctx: Context, r: ReminderEntity) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.startMs - 60_000, pi(ctx, "reminder", r.id))
    }
    fun cancel(ctx: Context, id: Long) = ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx, "reminder", id))

    fun scheduleRecording(ctx: Context, r: RecordingEntity) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, (r.startMs - 30_000).coerceAtLeast(System.currentTimeMillis() + 1000), pi(ctx, "record", r.id))
    }
    fun cancelRecording(ctx: Context, id: Long) = ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx, "record", id))

    suspend fun rescheduleAll(ctx: Context) {
        val now = System.currentTimeMillis()
        ServiceLocator.db.user().remindersList(now).forEach { schedule(ctx, it) }
        ServiceLocator.db.user().scheduledRecordings(now).forEach { scheduleRecording(ctx, it) }
    }
}
