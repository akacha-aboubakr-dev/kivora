package com.kivora.tv

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.kivora.tv.data.remote.Http
import com.kivora.tv.work.UpdateWorker
import kotlinx.coroutines.launch

class KivoraApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        ServiceLocator.appScope.launch {
            ServiceLocator.repo.ensureProfile()
            UpdateWorker.schedule(this@KivoraApp, 0)   // night-time refresh removed: updates now run at launch, with a safety net
            com.kivora.tv.work.Reminders.rescheduleAll(this@KivoraApp)
            runCatching { ServiceLocator.repo.guard() }
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("reminders", getString(R.string.notif_reminders), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("recording", getString(R.string.notif_recording), NotificationManager.IMPORTANCE_LOW))
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { Http.client }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.20).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(300L * 1024 * 1024).build() }
        .respectCacheHeaders(false)
        .crossfade(false)
        .allowRgb565(true)
        .diskCachePolicy(CachePolicy.ENABLED)
        .build()
}
