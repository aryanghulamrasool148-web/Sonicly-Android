package com.sonicly.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

data class Track(val id: Long, val title: String, val artist: String, val uri: String)

class MainActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private val tracks = mutableListOf<Track>()
    private val requestCode = 41

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        if (hasAudioPermission()) loadTracks() else requestAudioPermission()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 16)
            setBackgroundColor(0xFF101018.toInt())
        }
        val brand = TextView(this).apply {
            text = "SONICLY"
            textSize = 13f
            letterSpacing = .24f
            setTextColor(0xFFB69CFF.toInt())
        }
        val heading = TextView(this).apply {
            text = "Your music."
            textSize = 30f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 8, 0, 4)
        }
        status = TextView(this).apply {
            text = "Your phone library"
            textSize = 14f
            setTextColor(0xFFAAA7B8.toInt())
            setPadding(0, 4, 0, 18)
        }
        val refresh = Button(this).apply {
            text = "SCAN MUSIC"
            setOnClickListener { if (hasAudioPermission()) loadTracks() else requestAudioPermission() }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(brand)
        root.addView(heading)
        root.addView(status)
        root.addView(refresh, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAudioPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        ActivityCompat.requestPermissions(this, arrayOf(permission), requestCode)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) loadTracks()
        else if (requestCode == this.requestCode) status.text = "Allow music access to scan songs on your phone."
    }

    private fun loadTracks() {
        tracks.clear()
        list.removeAllViews()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        val cursor: Cursor? = contentResolver.query(collection, projection, selection, null, sort)
        cursor?.use {
            val idCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            while (it.moveToNext()) {
                val id = it.getLong(idCol)
                val uri = android.content.ContentUris.withAppendedId(collection, id).toString()
                tracks += Track(id, it.getString(titleCol) ?: "Unknown title", it.getString(artistCol) ?: "Unknown artist", uri)
            }
        }
        status.text = if (tracks.isEmpty()) "No local music found. Add audio files, then scan again." else "${tracks.size} songs on this device"
        tracks.forEachIndexed { index, track ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(12, 13, 12, 13)
                setBackgroundColor(if (index % 2 == 0) 0xFF191923.toInt() else 0xFF14141D.toInt())
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val title = TextView(this).apply { text = track.title; textSize = 16f; setTextColor(0xFFFFFFFF.toInt()); maxLines = 1 }
            val artist = TextView(this).apply { text = track.artist; textSize = 12f; setTextColor(0xFFAAA7B8.toInt()); maxLines = 1 }
            info.addView(title); info.addView(artist)
            row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val play = TextView(this).apply { text = "▶"; textSize = 22f; setTextColor(0xFFB69CFF.toInt()); setPadding(18, 8, 8, 8) }
            play.setOnClickListener {
                val intent = Intent(this, MusicService::class.java).apply {
                    action = MusicService.ACTION_PLAY
                    putExtra(MusicService.EXTRA_URI, track.uri)
                    putExtra(MusicService.EXTRA_TITLE, track.title)
                    putExtra(MusicService.EXTRA_ARTIST, track.artist)
                }
                ContextCompat.startForegroundService(this, intent)
                Toast.makeText(this, "Playing ${track.title}", Toast.LENGTH_SHORT).show()
            }
            row.addView(play)
            list.addView(row)
            val divider = android.view.View(this).apply { setBackgroundColor(0xFF292936.toInt()) }
            list.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
    }
}