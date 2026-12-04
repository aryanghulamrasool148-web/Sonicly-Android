package com.sonicly.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class PlayerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val serviceIntent = Intent(context, MusicPlaybackService::class.java).setAction(intent.action)
        // The playback service is already foreground while its notification is visible.
        // Use startService for notification actions to avoid a redundant foreground-service launch.
        try {
            context.startService(serviceIntent)
        } catch (_: IllegalStateException) {
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
