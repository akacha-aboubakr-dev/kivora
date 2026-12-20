package com.kivora.tv.player

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import kotlinx.coroutines.*
import java.io.File

class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Long, Job>()
    @Volatile private var stopFlags = HashSet<Long>()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra("id", 0) ?: 0
        if (intent?.getBooleanExtra("stop", false) == true) { stopFlags.add(id); return START_NOT_STICKY }
        startForeground(1000 + id.toInt(), NotificationCompat.Builder(this, "recording").setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.recording_in_progress)).setOngoing(true).build())
        if (jobs[id]?.isActive == true) return START_NOT_STICKY
        jobs[id] = scope.launch {
            val dao = ServiceLocator.db.user()
            val rec = dao.recording(id) ?: return@launch
            val dir = ServiceLocator.prefs.recordDir.value.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory && it.canWrite() }
                ?: File(getExternalFilesDir(null) ?: filesDir, "Recordings")
            val file = File(dir, "${rec.title.replace(Regex("[^A-Za-z0-9 _-]"), "_")}_${rec.startMs}.ts")
            dao.updateRecording(rec.copy(status = "RECORDING", filePath = file.absolutePath))
            val rec2 = StreamRecorder(rec.url)
            val ok = try {
                rec2.record(file) { System.currentTimeMillis() >= rec.endMs || id in stopFlags }; true
            } catch (_: Exception) { false }
            dao.updateRecording((dao.recording(id) ?: rec).copy(status = if (ok || rec2.bytes > 0) "DONE" else "FAILED", filePath = file.absolutePath, bytes = rec2.bytes))
            stopFlags.remove(id)
            if (jobs.values.count { it.isActive } <= 1) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        fun intent(ctx: Context, id: Long) = Intent(ctx, RecordingService::class.java).putExtra("id", id)
        fun stop(ctx: Context, id: Long) = ctx.startService(Intent(ctx, RecordingService::class.java).putExtra("id", id).putExtra("stop", true))
    }
}
