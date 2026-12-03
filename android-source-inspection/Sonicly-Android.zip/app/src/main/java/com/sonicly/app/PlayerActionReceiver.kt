package com.sonicly.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class PlayerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val serviceIntent = Intent(context, MusicPlaybackService::class.java).setAction(intent.action)
        ContextCompat.startForegroundService(context, serviceIntent)
    }
}
