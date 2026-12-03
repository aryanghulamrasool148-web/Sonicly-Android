package com.sonicly.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray
import org.json.JSONObject

class MusicPlaybackService : Service() {
    private var player: ExoPlayer? = null
    private var trackTitle = "Sonicly"
    private var trackArtist = "Music player"

    private data class Chapter(val position: Long, val title: String)

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build().also { exo ->
            exo.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    updateState()
                    refreshNotification()
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    updateState()
                    refreshNotification()
                }
            })
        }
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val url = intent.getStringExtra(EXTRA_URL)
                trackTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Sonicly" }
                trackArtist = intent.getStringExtra(EXTRA_ARTIST).orEmpty().ifBlank { "Music player" }
                if (!url.isNullOrBlank()) {
                    player?.setMediaItem(MediaItem.fromUri(url))
                    player?.prepare()
                    player?.play()
                    intent.getStringExtra(EXTRA_CHAPTERS)?.let { saveChapters(it) }
                }
                startForeground(NOTIFICATION_ID, buildNotification())
            }
            ACTION_PAUSE -> player?.pause()
            ACTION_TOGGLE -> if (player?.isPlaying == true) player?.pause() else player?.play()
            ACTION_BACK -> player?.seekTo(((player?.currentPosition ?: 0L) - 10_000L).coerceAtLeast(0L))
            ACTION_FORWARD -> player?.seekTo((player?.currentPosition ?: 0L) + 10_000L)
            ACTION_SEEK -> player?.seekTo(intent.getLongExtra(EXTRA_POSITION, 0L))
            ACTION_CHAPTER_BACK -> seekToPreviousChapter()
            ACTION_CHAPTER_NEXT -> seekToNextChapter()
            ACTION_SAVE_CHAPTER -> saveCurrentChapter(intent.getStringExtra(EXTRA_CHAPTER_TITLE).orEmpty())
            ACTION_SET_CHAPTERS -> intent.getStringExtra(EXTRA_CHAPTERS)?.let { saveChapters(it) }
        }
        updateState()
        if ((player?.mediaItemCount ?: 0) > 0) refreshNotification()
        return START_STICKY
    }

    private fun chapterPrefsKey(): String {
        val mediaUrl = player?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
        return "chapters_${mediaUrl.hashCode()}"
    }

    private fun savedChapters(): List<Chapter> {
        val raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString(chapterPrefsKey(), "").orEmpty()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            val position = parts.firstOrNull()?.toLongOrNull()
            if (position == null || parts.size < 2) null else Chapter(position, parts[1])
        }.sortedBy { it.position }.toList()
    }

    private fun saveChapters(json: String) {
        try {
            val array = JSONArray(json)
            val chapters = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val seconds = item.optDouble("time", Double.NaN)
                val title = item.optString("title", "").replace("|", " ").replace("\n", " ").trim()
                if (!seconds.isFinite() || seconds < 0 || title.isBlank()) null
                else Chapter((seconds * 1000).toLong(), title)
            }.sortedBy { it.position }
            val stored = chapters.joinToString("\n") { "${it.position}|${it.title}" }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(chapterPrefsKey(), stored).apply()
        } catch (_: Exception) {
            Toast.makeText(this, "Could not sync chapter markers", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveCurrentChapter(requestedTitle: String) {
        val currentPlayer = player
        if (currentPlayer?.currentMediaItem == null) {
            Toast.makeText(this, "Start playing audio before saving a chapter", Toast.LENGTH_SHORT).show()
            return
        }
        val chapters = savedChapters().toMutableList()
        val position = currentPlayer.currentPosition
        val title = requestedTitle.replace("|", " ").replace("\n", " ").trim()
            .ifBlank { "Chapter ${chapters.size + 1}" }
        chapters.removeAll { kotlin.math.abs(it.position - position) < 1500L }
        chapters.add(Chapter(position, title))
        val stored = chapters.sortedBy { it.position }.joinToString("\n") { "${it.position}|${it.title}" }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(chapterPrefsKey(), stored).apply()
        refreshNotification()
        Toast.makeText(this, "Saved: $title", Toast.LENGTH_SHORT).show()
    }

    private fun seekToPreviousChapter() {
        val position = player?.currentPosition ?: return
        val previous = savedChapters().lastOrNull { it.position < position - 1500L }
        if (previous != null) player?.seekTo(previous.position)
    }

    private fun seekToNextChapter() {
        val position = player?.currentPosition ?: return
        val next = savedChapters().firstOrNull { it.position > position + 1500L }
        if (next != null) player?.seekTo(next.position)
    }

    private fun updateState() {
        val current = player
        getSharedPreferences("sonicly_player_state", MODE_PRIVATE).edit()
            .putLong("position", current?.currentPosition ?: 0L)
            .putLong("duration", (current?.duration ?: 0L).coerceAtLeast(0L))
            .putBoolean("playing", current?.isPlaying == true)
            .apply()
    }

    private fun refreshNotification() {
        if ((player?.mediaItemCount ?: 0) > 0) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val playing = player?.isPlaying == true
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(trackTitle)
            .setContentText(trackArtist)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_previous, "Previous chapter", action(ACTION_CHAPTER_BACK, 1))
            .addAction(android.R.drawable.ic_media_rew, "−10 sec", action(ACTION_BACK, 2))
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play", action(ACTION_TOGGLE, 3))
            .addAction(android.R.drawable.ic_media_ff, "+10 sec", action(ACTION_FORWARD, 4))
            .addAction(android.R.drawable.ic_media_next, "Next chapter", action(ACTION_CHAPTER_NEXT, 5))
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setShowActionsInCompactView(0, 2, 4))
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
        updateState()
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
        const val ACTION_SAVE_CHAPTER = "com.sonicly.SAVE_CHAPTER"
        const val ACTION_SEEK = "com.sonicly.SEEK"
        const val ACTION_SET_CHAPTERS = "com.sonicly.SET_CHAPTERS"
        const val EXTRA_URL = "audio_url"
        const val EXTRA_TITLE = "track_title"
        const val EXTRA_ARTIST = "track_artist"
        const val EXTRA_CHAPTERS = "chapters_json"
        const val EXTRA_POSITION = "position_ms"
        const val EXTRA_CHAPTER_TITLE = "chapter_title"
        const val CHANNEL_ID = "sonicly_playback"
        const val NOTIFICATION_ID = 42
        private const val PREFS = "sonicly_chapters"
    }
}
