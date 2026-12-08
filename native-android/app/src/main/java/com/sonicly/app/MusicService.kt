package com.sonicly.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

class MusicService : Service() {
    private var player: ExoPlayer? = null
    private var title = "Sonicly"
    private var artist = "Music player"

    override fun onCreate() {
        super.onCreate()
        createChannel()
        player = ExoPlayer.Builder(this).build().also { p ->
            p.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { updateNotification() }
                override fun onPlaybackStateChanged(playbackState: Int) { updateNotification() }
                override fun onAudioSessionIdChanged(audioSessionId: Int) { broadcastAudioSession(audioSessionId) }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                title = intent.getStringExtra(EXTRA_TITLE) ?: "Sonicly"
                artist = intent.getStringExtra(EXTRA_ARTIST) ?: "Music player"
                val uri = intent.getStringExtra(EXTRA_URI)
                if (uri != null) {
                    startForeground(NOTIFICATION_ID, notification())
                    player?.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
                    player?.prepare()
                    player?.play()
                    player?.audioSessionId?.let { broadcastAudioSession(it) }
                }
            }
            ACTION_PAUSE -> player?.pause()
            ACTION_RESUME -> player?.play()
            ACTION_STOP -> { player?.stop(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        }
        updateNotification()
        return START_STICKY
    }

    private fun broadcastAudioSession(sessionId: Int) {
        if (sessionId > 0) sendBroadcast(Intent(ACTION_AUDIO_SESSION).setPackage(packageName).putExtra(EXTRA_AUDIO_SESSION, sessionId))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Music playback", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Playback controls for Sonicly"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val pauseAction = Intent(this, MusicService::class.java).setAction(if (player?.isPlaying == true) ACTION_PAUSE else ACTION_RESUME)
        val pause = PendingIntent.getService(this, 1, pauseAction, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, MusicService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(open)
            .setOngoing(player?.isPlaying == true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_pause, if (player?.isPlaying == true) "Pause" else "Play", pause)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PLAY = "com.sonicly.app.PLAY"
        const val ACTION_PAUSE = "com.sonicly.app.PAUSE"
        const val ACTION_RESUME = "com.sonicly.app.RESUME"
        const val ACTION_STOP = "com.sonicly.app.STOP"
        const val ACTION_AUDIO_SESSION = "com.sonicly.app.AUDIO_SESSION"
        const val EXTRA_AUDIO_SESSION = "audio_session_id"
        const val EXTRA_URI = "track_uri"
        const val EXTRA_TITLE = "track_title"
        const val EXTRA_ARTIST = "track_artist"
        private const val CHANNEL_ID = "sonicly_playback"
        private const val NOTIFICATION_ID = 7101
    }
}
