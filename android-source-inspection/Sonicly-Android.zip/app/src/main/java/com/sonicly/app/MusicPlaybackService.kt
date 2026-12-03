package com.sonicly.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer

class MusicPlaybackService : Service() {
    private var player: ExoPlayer? = null
    private var chapterSeconds = 30_000L

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val url = intent.getStringExtra(EXTRA_URL)
                if (!url.isNullOrBlank()) {
                    player?.setMediaItem(MediaItem.fromUri(url))
                    player?.prepare()
                    player?.play()
                }
                startForeground(NOTIFICATION_ID, buildNotification())
            }
            ACTION_PAUSE -> player?.pause()
            ACTION_TOGGLE -> if (player?.isPlaying == true) player?.pause() else player?.play()
            ACTION_BACK -> player?.seekTo((player?.currentPosition ?: 0L) - 10_000L)
            ACTION_FORWARD -> player?.seekTo((player?.currentPosition ?: 0L) + 10_000L)
            ACTION_CHAPTER_BACK -> player?.seekTo((((player?.currentPosition ?: 0L) / chapterSeconds) - 1).coerceAtLeast(0) * chapterSeconds)
            ACTION_CHAPTER_NEXT -> player?.seekTo((((player?.currentPosition ?: 0L) / chapterSeconds) + 1) * chapterSeconds)
        }
        if (player?.mediaItemCount ?: 0 > 0) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildNotification())
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val playing = player?.isPlaying == true
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Sonicly")
            .setContentText(if (playing) "Playing audio" else "Playback paused")
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_previous, "Chapter −", action(ACTION_CHAPTER_BACK, 1))
            .addAction(android.R.drawable.ic_media_rew, "−10 sec", action(ACTION_BACK, 2))
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play", action(ACTION_TOGGLE, 3))
            .addAction(android.R.drawable.ic_media_ff, "+10 sec", action(ACTION_FORWARD, 4))
            .addAction(android.R.drawable.ic_media_next, "Chapter +", action(ACTION_CHAPTER_NEXT, 5))
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle())
            .build()
    }

    private fun action(action: String, request: Int): PendingIntent {
        val intent = Intent(this, PlayerActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(this, request, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Sonicly playback", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PLAY = "com.sonicly.PLAY"
        const val ACTION_PAUSE = "com.sonicly.PAUSE"
        const val ACTION_TOGGLE = "com.sonicly.TOGGLE"
        const val ACTION_BACK = "com.sonicly.BACK"
        const val ACTION_FORWARD = "com.sonicly.FORWARD"
        const val ACTION_CHAPTER_BACK = "com.sonicly.CHAPTER_BACK"
        const val ACTION_CHAPTER_NEXT = "com.sonicly.CHAPTER_NEXT"
        const val EXTRA_URL = "audio_url"
        const val CHANNEL_ID = "sonicly_playback"
        const val NOTIFICATION_ID = 42
    }
}
