package com.sonicly.three

import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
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
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var presetReverb: PresetReverb? = null
    private val progressHandler by lazy { android.os.Handler(mainLooper) }
    private val progressTask = object : Runnable {
        override fun run() {
            val active = player
            if (active != null) {
                sendBroadcast(Intent(ACTION_PROGRESS).setPackage(packageName)
                    .putExtra("position", active.currentPosition.coerceAtLeast(0L))
                    .putExtra("duration", active.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L)
                    .putExtra("playing", active.isPlaying)
            .putExtra("mediaId", active.currentMediaItem?.mediaId ?: "")
            .putExtra("title", active.mediaMetadata.title?.toString() ?: "")
            .putExtra("artist", active.mediaMetadata.artist?.toString() ?: ""))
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
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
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
                    val ids = intent.getStringArrayListExtra("queueIds")
                    val urls = intent.getStringArrayListExtra("queueUrls")
                    val titles = intent.getStringArrayListExtra("queueTitles")
                    val artists = intent.getStringArrayListExtra("queueArtists")
                    val artworks = intent.getStringArrayListExtra("queueArtwork")
                    val items = if (!urls.isNullOrEmpty()) {
                        urls.mapIndexed { index, itemUrl ->
                            val metadata = MediaMetadata.Builder()
                                .setTitle(titles?.getOrNull(index) ?: "Unknown title")
                                .setArtist(artists?.getOrNull(index) ?: "Unknown artist")
                                .setAlbum("Sonicly 3.0")
                                .apply { artworks?.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) } }
                                .build()
                            MediaItem.Builder().setMediaId(ids?.getOrNull(index) ?: "sonicly-track-$index")
                                .setUri(Uri.parse(itemUrl)).setMediaMetadata(metadata).build()
                        }
                    } else {
                        val metadata = MediaMetadata.Builder()
                            .setTitle(intent.getStringExtra("title") ?: "Unknown title")
                            .setArtist(intent.getStringExtra("artist") ?: "Unknown artist")
                            .setAlbum("Sonicly 3.0")
                            .apply { intent.getStringExtra("artwork")?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) } }
                            .build()
                        listOf(MediaItem.Builder().setUri(Uri.parse(url)).setMediaMetadata(metadata).build())
                    }
                    val startIndex = intent.getIntExtra("queueIndex", 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
                    player?.setMediaItems(items, startIndex, 0L)
                    player?.prepare()
                    player?.play()
                }
            }
            ACTION_PAUSE -> player?.pause()
            ACTION_RESUME -> player?.play()
            ACTION_SEEK -> player?.seekTo(intent.getLongExtra("position", 0L).coerceAtLeast(0L))
            ACTION_EFFECTS -> applyAudioEffects(intent.getFloatArrayExtra("values") ?: FloatArray(5), intent.getBooleanExtra("bassBoost", false), intent.getStringExtra("reverb") ?: "Off")
            ACTION_STOP -> {
                player?.stop()
                stopSelf()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }


    private fun applyAudioEffects(values: FloatArray, boost: Boolean, reverb: String) {
        val sessionId = player?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        releaseAudioEffects()
        try {
            val eq = Equalizer(0, sessionId)
            val range = eq.bandLevelRange
            val targetFrequencies = floatArrayOf(60f, 250f, 1000f, 4000f, 10000f)
            for (band in 0 until eq.numberOfBands.toInt()) {
                val centerHz = eq.getCenterFreq(band.toShort()).toFloat() / 1000f
                val nearest = targetFrequencies.indices.minByOrNull { kotlin.math.abs(targetFrequencies[it] - centerHz) } ?: 0
                val requested = ((values.getOrNull(nearest) ?: 0f) * 100f).toInt()
                val clamped = requested.coerceIn(range[0].toInt(), range[1].toInt())
                eq.setBandLevel(band.toShort(), clamped.toShort())
            }
            eq.enabled = true
            equalizer = eq
        } catch (_: Exception) { equalizer = null }
        try {
            val bass = BassBoost(0, sessionId)
            bass.setStrength(if (boost) 850.toShort() else 0.toShort())
            bass.enabled = boost
            bassBoost = bass
        } catch (_: Exception) { bassBoost = null }
        try {
            val effect = PresetReverb(0, sessionId)
            val preset = when (reverb) {
                "Small Room" -> PresetReverb.PRESET_SMALLROOM
                "Room" -> PresetReverb.PRESET_MEDIUMROOM
                "Large Room" -> PresetReverb.PRESET_LARGEROOM
                "Hall" -> PresetReverb.PRESET_MEDIUMHALL
                "Cathedral" -> PresetReverb.PRESET_LARGEHALL
                "Plate" -> PresetReverb.PRESET_PLATE
                else -> PresetReverb.PRESET_NONE
            }
            effect.preset = preset
            effect.enabled = reverb != "Off"
            presetReverb = effect
        } catch (_: Exception) { presetReverb = null }
    }

    private fun releaseAudioEffects() {
        try { equalizer?.release() } catch (_: Exception) { }
        try { bassBoost?.release() } catch (_: Exception) { }
        try { presetReverb?.release() } catch (_: Exception) { }
        equalizer = null
        bassBoost = null
        presetReverb = null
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
        releaseAudioEffects()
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
        const val ACTION_EFFECTS = "com.sonicly.three.action.EFFECTS"
        const val ACTION_STOP = "com.sonicly.three.action.STOP"
        const val ACTION_PROGRESS = "com.sonicly.three.action.PROGRESS"
    }
}
