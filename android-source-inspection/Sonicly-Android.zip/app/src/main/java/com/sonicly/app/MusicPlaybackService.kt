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
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import android.support.v4.media.MediaMetadataCompat
import org.json.JSONArray

class MusicPlaybackService : Service() {
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSessionCompat? = null
    private var trackTitle = "Sonicly"
    private var trackArtist = "Music player"
    private var externalMode = false
    private var externalPlaying = false
    private var externalPosition = 0L
    private var externalDuration = 0L

    private data class Chapter(val position: Long, val title: String)

    override fun onCreate() {
        super.onCreate()
        createChannel()
        mediaSession = MediaSessionCompat(this, "SoniclyPlayback").apply {
            setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (externalMode) { externalPlaying = true; MainActivity.dispatchNativeMediaAction("play") } else player?.play(); updateState(); refreshNotification() }
                override fun onPause() { if (externalMode) { externalPlaying = false; MainActivity.dispatchNativeMediaAction("pause") } else player?.pause(); updateState(); refreshNotification() }
                override fun onSeekTo(pos: Long) { if (externalMode) { externalPosition = pos; MainActivity.dispatchNativeMediaAction("seekto", pos) } else player?.seekTo(pos); updateState(); refreshNotification() }
                override fun onSkipToPrevious() { if (externalMode) MainActivity.dispatchNativeMediaAction("previoustrack") else seekToPreviousChapter(); updateState(); refreshNotification() }
                override fun onSkipToNext() { if (externalMode) MainActivity.dispatchNativeMediaAction("nexttrack") else seekToNextChapter(); updateState(); refreshNotification() }
                override fun onFastForward() { if (externalMode) MainActivity.dispatchNativeMediaAction("seekforward") else player?.seekTo((player?.currentPosition ?: 0L) + 10_000L); updateState(); refreshNotification() }
                override fun onRewind() { if (externalMode) MainActivity.dispatchNativeMediaAction("seekbackward") else player?.seekTo(((player?.currentPosition ?: 0L) - 10_000L).coerceAtLeast(0L)); updateState(); refreshNotification() }
            })
            isActive = true
        }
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
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    updateState()
                    refreshNotification()
                }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_WEB_STATE -> {
                externalMode = true
                trackTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Sonicly" }
                trackArtist = intent.getStringExtra(EXTRA_ARTIST).orEmpty().ifBlank { "Music player" }
                externalPlaying = intent.getBooleanExtra(EXTRA_WEB_PLAYING, false)
                externalPosition = intent.getLongExtra(EXTRA_WEB_POSITION, 0L)
                externalDuration = intent.getLongExtra(EXTRA_WEB_DURATION, 0L)
                if (player?.isPlaying == true) player?.pause()
                startForeground(NOTIFICATION_ID, buildNotification())
            }
            ACTION_PLAY -> {
                externalMode = false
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
            ACTION_PAUSE -> if (externalMode) { externalPlaying = false; MainActivity.dispatchNativeMediaAction("pause") } else player?.pause()
            ACTION_TOGGLE -> if (externalMode) { externalPlaying = !externalPlaying; MainActivity.dispatchNativeMediaAction("toggle") } else if (player?.isPlaying == true) player?.pause() else player?.play()
            ACTION_BACK -> if (externalMode) MainActivity.dispatchNativeMediaAction("seekbackward") else player?.seekTo(((player?.currentPosition ?: 0L) - 10_000L).coerceAtLeast(0L))
            ACTION_FORWARD -> if (externalMode) MainActivity.dispatchNativeMediaAction("seekforward") else player?.seekTo((player?.currentPosition ?: 0L) + 10_000L)
            ACTION_SEEK -> if (externalMode) MainActivity.dispatchNativeMediaAction("seekto", intent.getLongExtra(EXTRA_POSITION, 0L)) else player?.seekTo(intent.getLongExtra(EXTRA_POSITION, 0L))
            ACTION_CHAPTER_BACK -> if (externalMode) MainActivity.dispatchNativeMediaAction("chapterback") else seekToPreviousChapter()
            ACTION_CHAPTER_NEXT -> if (externalMode) MainActivity.dispatchNativeMediaAction("chapternext") else seekToNextChapter()
            ACTION_SAVE_CHAPTER -> saveCurrentChapter(intent.getStringExtra(EXTRA_CHAPTER_TITLE).orEmpty())
            ACTION_SET_CHAPTERS -> intent.getStringExtra(EXTRA_CHAPTERS)?.let { saveChapters(it) }
        }
        updateState()
        if (externalMode || (player?.mediaItemCount ?: 0) > 0) {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIFICATION_ID, buildNotification())
            refreshNotification()
        }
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
        savedChapters().lastOrNull { it.position < position - 1500L }?.let { player?.seekTo(it.position) }
    }

    private fun seekToNextChapter() {
        val position = player?.currentPosition ?: return
        savedChapters().firstOrNull { it.position > position + 1500L }?.let { player?.seekTo(it.position) }
    }

    private fun updateState() {
        val current = player
        val position = if (externalMode) externalPosition else (current?.currentPosition ?: 0L)
        val duration = if (externalMode) externalDuration else (current?.duration ?: 0L).coerceAtLeast(0L)
        val playing = if (externalMode) externalPlaying else current?.isPlaying == true
        getSharedPreferences("sonicly_player_state", MODE_PRIVATE).edit()
            .putLong("position", position)
            .putLong("duration", duration)
            .putBoolean("playing", playing)
            .apply()
        mediaSession?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, trackTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, trackArtist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
                .build()
        )
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_FAST_FORWARD
        val state = if (externalMode) {
            if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        } else when (current?.playbackState) {
            Player.STATE_BUFFERING -> PlaybackStateCompat.STATE_BUFFERING
            Player.STATE_READY -> if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
            Player.STATE_ENDED -> PlaybackStateCompat.STATE_STOPPED
            else -> if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        }
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(state, position, if (playing) 1f else 0f)
                .build()
        )
    }

    private fun refreshNotification() {
        if (externalMode || (player?.mediaItemCount ?: 0) > 0) {
            updateState()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val playing = if (externalMode) externalPlaying else player?.isPlaying == true
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(this, 90, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val style = androidx.media.app.NotificationCompat.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0, 2, 4)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(trackTitle)
            .setContentText(trackArtist)
            .setContentIntent(contentIntent)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(android.R.drawable.ic_media_previous, "Previous chapter", action(ACTION_CHAPTER_BACK, 1))
            .addAction(android.R.drawable.ic_media_rew, "−10 sec", action(ACTION_BACK, 2))
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play", action(ACTION_TOGGLE, 3))
            .addAction(android.R.drawable.ic_media_ff, "+10 sec", action(ACTION_FORWARD, 4))
            .addAction(android.R.drawable.ic_media_next, "Next chapter", action(ACTION_CHAPTER_NEXT, 5))
            .setStyle(style)
            .build()
    }

    private fun action(action: String, request: Int): PendingIntent {
        val intent = Intent(this, PlayerActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(this, request, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(CHANNEL_ID, "Sonicly playback", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Music playback controls and current track"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    override fun onDestroy() {
        updateState()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_WEB_STATE = "com.sonicly.WEB_STATE"
        const val EXTRA_WEB_PLAYING = "web_playing"
        const val EXTRA_WEB_POSITION = "web_position"
        const val EXTRA_WEB_DURATION = "web_duration"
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
