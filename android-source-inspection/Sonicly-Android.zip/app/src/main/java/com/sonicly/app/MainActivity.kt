package com.sonicly.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }

        val url = findViewById<EditText>(R.id.audioUrl)
        val chapterName = findViewById<EditText>(R.id.chapterName)

        findViewById<Button>(R.id.playButton).setOnClickListener {
            val stream = url.text.toString().trim()
            if (!stream.startsWith("https://")) {
                Toast.makeText(this, "Enter a valid HTTPS audio URL", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val intent = Intent(this, MusicPlaybackService::class.java).apply {
                action = MusicPlaybackService.ACTION_PLAY
                putExtra(MusicPlaybackService.EXTRA_URL, stream)
            }
            ContextCompat.startForegroundService(this, intent)
        }

        findViewById<Button>(R.id.pauseButton).setOnClickListener {
            startService(Intent(this, MusicPlaybackService::class.java).setAction(MusicPlaybackService.ACTION_PAUSE))
        }

        findViewById<Button>(R.id.saveChapterButton).setOnClickListener {
            val name = chapterName.text.toString().trim()
            val intent = Intent(this, MusicPlaybackService::class.java).apply {
                action = MusicPlaybackService.ACTION_SAVE_CHAPTER
                putExtra(MusicPlaybackService.EXTRA_CHAPTER_TITLE, name)
            }
            startService(intent)
            chapterName.text.clear()
            Toast.makeText(this, "Saving chapter at the current playback position…", Toast.LENGTH_SHORT).show()
        }
    }
}
