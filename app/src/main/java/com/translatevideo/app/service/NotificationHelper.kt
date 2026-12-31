package com.translatevideo.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.translatevideo.app.MainActivity
import com.translatevideo.app.R

class NotificationHelper(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val systemManager = context.getSystemService(NotificationManager::class.java) ?: return
        val progressChannel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            context.getString(R.string.notification_channel_progress),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notification_channel_progress_desc)
            setShowBadge(false)
        }
        val doneChannel = NotificationChannel(
            DONE_CHANNEL_ID,
            context.getString(R.string.notification_channel_done),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_done_desc)
        }
        systemManager.createNotificationChannel(progressChannel)
        systemManager.createNotificationChannel(doneChannel)
    }

    fun buildProgressNotification(title: String, percent: Int, message: String, jobId: String): android.app.Notification {
        val safeTitle = title.take(60).ifBlank { "Video" }
        val openIntent = PendingIntent.getActivity(
            context,
            jobId.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                putExtra(MainActivity.EXTRA_OPEN_JOB_ID, jobId)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            context,
            jobId.hashCode() + 17,
            Intent(context, ProcessingService::class.java).apply {
                action = ProcessingService.ACTION_CANCEL
                putExtra(ProcessingService.EXTRA_JOB_ID, jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Đang xử lý: $safeTitle")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .addAction(R.drawable.ic_notification, "Hủy", cancelIntent)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun updateProgress(title: String, percent: Int, message: String, jobId: String) {
        if (!canNotify()) return
        runCatching {
            manager.notify(PROGRESS_NOTIFICATION_ID, buildProgressNotification(title, percent, message, jobId))
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyDone(jobId: String, title: String) {
        if (!canNotify()) return
        val safeTitle = title.take(60).ifBlank { "Video" }
        val openIntent = PendingIntent.getActivity(
            context,
            jobId.hashCode() + 31,
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                putExtra(MainActivity.EXTRA_OPEN_JOB_ID, jobId)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, DONE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Video đã sẵn sàng")
            .setContentText("$safeTitle đã được dịch và lồng tiếng tiếng Việt.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$safeTitle đã được dịch và lồng tiếng tiếng Việt. Chạm để xem và chia sẻ."))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { manager.notify(DONE_NOTIFICATION_ID, notification) }
    }

    fun cancelProgress() {
        runCatching { manager.cancel(PROGRESS_NOTIFICATION_ID) }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return manager.areNotificationsEnabled()
    }

    companion object {
        const val PROGRESS_CHANNEL_ID = "vidub_processing"
        const val DONE_CHANNEL_ID = "vidub_completed"
        const val PROGRESS_NOTIFICATION_ID = 4101
        const val DONE_NOTIFICATION_ID = 4102
    }
}
