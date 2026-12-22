package com.sonicly.three

import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.util.concurrent.TimeUnit

class SoniclyPlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private val progressHandler by lazy { android.os.Handler(mainLooper) }
    private val progressTask = object : Runnable {
        override fun run() {
            val active = player
            if (active != null) {
                sendBroadcast(Intent(ACTION_PROGRESS).setPackage(packageName)
                    .putExtra("position", active.currentPosition.coerceAtLeast(0L))
                    .putExtra("duration", active.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L)
                    .putExtra("playing", active.isPlaying))
            }
            progressHandler.postDelayed(this, 500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        broadcastProgress()
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        broadcastProgress()
                    }
                })
            }
        mediaSession = MediaSession.Builder(this, player!!).build()
        progressHandler.post(progressTask)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val url = intent.getStringExtra("url")
                if (!url.isNullOrBlank()) {
                    val metadata = MediaMetadata.Builder()
                        .setTitle(intent.getStringExtra("title") ?: "Unknown title")
                        .setArtist(intent.getStringExtra("artist") ?: "Unknown artist")
                        .setAlbum("Sonicly 3.0")
                        .apply {
                            intent.getStringExtra("artwork")?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
                        }
                        .build()
                    val item = MediaItem.Builder().setUri(Uri.parse(url)).setMediaMetadata(metadata).build()
                    player?.setMediaItem(item)
                    player?.prepare()
                    player?.play()
                }
            }
            ACTION_PAUSE -> player?.pause()
            ACTION_RESUME -> player?.play()
            ACTION_SEEK -> player?.seekTo(intent.getLongExtra("position", 0L).coerceAtLeast(0L))
            ACTION_STOP -> {
                player?.stop()
                stopSelf()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun broadcastProgress() {
        val active = player ?: return
        sendBroadcast(Intent(ACTION_PROGRESS).setPackage(packageName)
            .putExtra("position", active.currentPosition.coerceAtLeast(0L))
            .putExtra("duration", active.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L)
            .putExtra("playing", active.isPlaying))
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressTask)
        mediaSession?.run {
            this@SoniclyPlaybackService.player?.release()
            release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "com.sonicly.three.action.PLAY"
        const val ACTION_PAUSE = "com.sonicly.three.action.PAUSE"
        const val ACTION_RESUME = "com.sonicly.three.action.RESUME"
        const val ACTION_SEEK = "com.sonicly.three.action.SEEK"
        const val ACTION_STOP = "com.sonicly.three.action.STOP"
        const val ACTION_PROGRESS = "com.sonicly.three.action.PROGRESS"
    }
}
