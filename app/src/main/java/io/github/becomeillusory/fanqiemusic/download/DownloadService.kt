package io.github.becomeillusory.fanqiemusic.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.becomeillusory.fanqiemusic.R
import io.github.becomeillusory.fanqiemusic.ui.MainActivity

/**
 * 前台服务：下载/保存期间保活，通知栏显示大字进度与完成结果。
 * 切后台、锁屏不中断。
 */
class DownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        DownloadManager.init(this)
        DownloadManager.onStateChanged = { refresh() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildProgressNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        if (!DownloadManager.hasActive) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (DownloadManager.onStateChanged != null) {
            DownloadManager.onStateChanged = null
        }
        super.onDestroy()
    }

    private fun refresh() {
        val manager = getSystemService(NotificationManager::class.java)
        if (DownloadManager.hasActive) {
            manager.notify(NOTIF_ID, buildProgressNotification())
        } else {
            // 全部结束：发一条结果通知，然后停掉前台服务
            val items = DownloadManager.items.value
            val done = items.count { it.status == ItemStatus.DONE }
            val skipped = items.count { it.status == ItemStatus.SKIPPED }
            val failed = items.count { it.status == ItemStatus.FAILED }
            if (done + skipped + failed > 0) {
                manager.notify(RESULT_ID, buildResultNotification(done, skipped, failed))
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildProgressNotification(): Notification {
        val active = DownloadManager.activeItem
        val title = active?.let {
            if (it.song != null) "正在下载《${it.song.title}》" else "正在下载歌曲"
        } ?: "正在下载歌曲"
        val percent = active?.progress?.let { (it * 100).toInt() }
        val text = buildString {
            append(active?.phase ?: "请稍等")
            if (percent != null) append("  $percent%")
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (percent != null) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun buildResultNotification(done: Int, skipped: Int, failed: Int): Notification {
        val parts = mutableListOf<String>()
        if (done > 0) parts += "成功 $done 首"
        if (skipped > 0) parts += "已跳过 $skipped 首（已经有了）"
        if (failed > 0) parts += "失败 $failed 首，点开看看原因"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (failed > 0) "下载结束了，有没成功的" else "歌曲下载好了")
            .setContentText(parts.joinToString("，"))
            .setContentIntent(contentIntent())
            .setAutoCancel(true)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "歌曲下载", NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "显示下载进度和结果" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "download"
        private const val NOTIF_ID = 1001
        private const val RESULT_ID = 1002
    }
}
