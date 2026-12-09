package com.example.textreader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * 오디오 재생 중에만 켜지는 포그라운드 서비스.
 * 오디오(MediaPlayer) 자체는 MainActivity가 갖고 있고, 이 서비스는
 * 다른 앱 실행·바탕화면·화면 꺼짐 상태에서도 앱이 시스템에 의해 정리되지 않도록 붙잡아 주는 역할만 한다.
 * (정지 / 재생 완료 / 앱 종료 시 MainActivity가 stop()으로 끈다)
 */
class AudioKeepAliveService : Service() {

    companion object {
        private const val CHANNEL_ID = "audio_playback"
        private const val NOTI_ID = 1001
        private const val ACTION_STOP = "com.example.textreader.ACTION_STOP_AUDIO"

        /** 알림의 '정지' 버튼이 눌렸을 때 MainActivity가 처리할 동작 */
        var onStopRequested: (() -> Unit)? = null

        fun start(ctx: Context) {
            val i = Intent(ctx, AudioKeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, AudioKeepAliveService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            onStopRequested?.invoke()
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTI_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTI_ID, notification)
        }
        return START_NOT_STICKY
    }

    // 최근 앱 목록에서 앱을 밀어 종료하면 서비스도 함께 종료
    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "오디오 재생", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    @Suppress("DEPRECATION")
    private fun buildNotification(): Notification {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        else PendingIntent.FLAG_UPDATE_CURRENT

        val openIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        val openPi = openIntent?.let { PendingIntent.getActivity(this, 0, it, flags) }

        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, AudioKeepAliveService::class.java).setAction(ACTION_STOP),
            flags
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else Notification.Builder(this)

        return builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("오디오 재생 중")
            .setContentText("눌러서 앱으로 돌아가기")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_media_pause, "정지", stopPi)
            .build()
    }
}
