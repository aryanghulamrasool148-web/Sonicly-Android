package com.sonicly.three

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

internal object SoniclyAudioSession { @Volatile var id: Int = 0 }

class SoniclyPlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val exo = ExoPlayer.Builder(this).setAudioAttributes(attributes, true).setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000L).setSeekForwardIncrementMs(10_000L).build()
        player = exo
        SoniclyAudioSession.id = exo.audioSessionId
        session = MediaSession.Builder(this, exo).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() {
        session?.release()
        session = null
        player?.release()
        player = null
        SoniclyAudioSession.id = 0
        super.onDestroy()
    }
}
