package com.example.wallpaperapp.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.wallpaperapp.WallpaperApplication
import kotlinx.coroutines.CancellationException

class WallpaperWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return createForegroundInfo()
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val channelId = NOTIFICATION_CHANNEL_ID
        val notificationId = NOTIFICATION_ID

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Wallpaper Rotation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background wallpaper rotation service"
            }
            val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle("Updating Wallpaper")
            .setContentText("Rotating quote and background wallpaper...")
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    override suspend fun doWork(): Result {
        Log.d("WallpaperWorker", "Starting scheduled wallpaper rotation work (attempt $runAttemptCount)...")

        if (runAttemptCount >= MAX_RUN_ATTEMPTS) {
            Log.e("WallpaperWorker", "Max run attempt count ($runAttemptCount) exceeded; failing worker job")
            return Result.failure()
        }

        try {
            setForeground(getForegroundInfo())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WallpaperWorker", "Failed to promote worker to foreground", e)
        }

        val app = applicationContext as? WallpaperApplication
        if (app == null) {
            Log.e("WallpaperWorker", "Application instance is null; failing worker job")
            return Result.failure()
        }

        val rotateWallpaperUseCase = app.container.rotateWallpaperUseCase
        val result = rotateWallpaperUseCase()

        return if (result.isSuccess) {
            Log.d("WallpaperWorker", "Wallpaper rotation executed successfully")
            Result.success()
        } else {
            val exception = result.exceptionOrNull()
            Log.e("WallpaperWorker", "Wallpaper rotation failed", exception)
            when (exception) {
                is IllegalStateException -> {
                    // Permanent error (empty asset pool, invalid configuration) -> fail without infinite retries
                    Log.e("WallpaperWorker", "Permanent failure encountered: ${exception.message}")
                    Result.failure()
                }
                else -> {
                    // Transient error -> retry according to WorkManager exponential backoff policy up to MAX_RUN_ATTEMPTS
                    Log.w("WallpaperWorker", "Transient error encountered; requesting WorkManager retry")
                    Result.retry()
                }
            }
        }
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "wallpaper_rotation_channel"
        const val NOTIFICATION_ID = 1001
        const val MAX_RUN_ATTEMPTS = 3
    }
}
