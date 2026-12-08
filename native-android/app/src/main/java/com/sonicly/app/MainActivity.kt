package com.sonicly.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class Track(val id: Long, val title: String, val artist: String, val uri: String)

class MainActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var playerPanel: LinearLayout
    private lateinit var nowTitle: TextView
    private lateinit var nowArtist: TextView
    private lateinit var discView: BassDiscView
    private val tracks = mutableListOf<Track>()
    private val requestCode = 41
    private val visualizerPermissionCode = 43
    private var pendingTrack: Track? = null
    private var visualizer: Visualizer? = null

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val sessionId = intent?.getIntExtra(MusicService.EXTRA_AUDIO_SESSION, 0) ?: 0
            if (sessionId > 0 && hasVisualizerPermission()) attachVisualizer(sessionId)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        if (hasAudioPermission()) loadTracks() else requestAudioPermission()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(MusicService.ACTION_AUDIO_SESSION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sessionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(sessionReceiver, filter)
    }

    override fun onStop() {
        try { unregisterReceiver(sessionReceiver) } catch (_: IllegalArgumentException) {}
        releaseVisualizer()
        super.onStop()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 12)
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

        playerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(10, 8, 10, 8)
            setBackgroundColor(0xFF191923.toInt())
            visibility = View.GONE
        }
        discView = BassDiscView(this)
        playerPanel.addView(discView, LinearLayout.LayoutParams(dp(156), dp(156)))
        nowTitle = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
        }
        nowArtist = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFAAA7B8.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
        }
        playerPanel.addView(nowTitle)
        playerPanel.addView(nowArtist)

        root.addView(brand)
        root.addView(heading)
        root.addView(status)
        root.addView(refresh, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(playerPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(210)))
        setContentView(root)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasVisualizerPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestAudioPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        ActivityCompat.requestPermissions(this, arrayOf(permission), requestCode)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) loadTracks()
        else if (requestCode == this.requestCode) status.text = "Allow music access to scan songs on your phone."
        if (requestCode == visualizerPermissionCode) {
            val track = pendingTrack
            pendingTrack = null
            if (track != null) playTrack(track)
        }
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
                if (!hasVisualizerPermission()) {
                    pendingTrack = track
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), visualizerPermissionCode)
                } else playTrack(track)
            }
            row.addView(play)
            row.setOnClickListener {
                if (!hasVisualizerPermission()) {
                    pendingTrack = track
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), visualizerPermissionCode)
                } else playTrack(track)
            }
            list.addView(row)
            val divider = View(this).apply { setBackgroundColor(0xFF292936.toInt()) }
            list.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
    }

    private fun playTrack(track: Track) {
        nowTitle.text = track.title
        nowArtist.text = track.artist
        playerPanel.visibility = View.VISIBLE
        val intent = Intent(this, MusicService::class.java).apply {
            action = MusicService.ACTION_PLAY
            putExtra(MusicService.EXTRA_URI, track.uri)
            putExtra(MusicService.EXTRA_TITLE, track.title)
            putExtra(MusicService.EXTRA_ARTIST, track.artist)
        }
        ContextCompat.startForegroundService(this, intent)
        Toast.makeText(this, "Playing ${track.title}", Toast.LENGTH_SHORT).show()
    }

    private fun attachVisualizer(sessionId: Int) {
        releaseVisualizer()
        if (!hasVisualizerPermission()) return
        try {
            val captureSize = Visualizer.getCaptureSizeRange()[1]
            visualizer = Visualizer(sessionId).apply {
                this.captureSize = captureSize
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft == null) return
                        val levels = FloatArray(36)
                        for (i in levels.indices) {
                            val bin = (i / 3 + 1).coerceAtMost((fft.size / 2) - 1)
                            val real = fft[bin * 2].toInt()
                            val imag = fft[bin * 2 + 1].toInt()
                            val magnitude = sqrt((real * real + imag * imag).toFloat())
                            val bassWeight = if (i < 12) 1.5f else 1f
                            levels[i] = ((magnitude / 38f) * bassWeight).coerceIn(0.08f, 1f)
                        }
                        runOnUiThread { discView.setLevels(levels) }
                    }
                }, Visualizer.getMaxCaptureRate() / 2, false, true)
                enabled = true
            }
        } catch (_: Exception) {
            discView.setLevels(FloatArray(36) { 0.12f })
        }
    }

    private fun releaseVisualizer() {
        try { visualizer?.enabled = false; visualizer?.release() } catch (_: Exception) {}
        visualizer = null
    }
}

class BassDiscView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    @Volatile private var levels = FloatArray(36) { 0.12f }
    private val density = resources.displayMetrics.density
    private var rotation = 0f

    fun setLevels(values: FloatArray) {
        levels = values.copyOf()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(width, height) * 0.47f
        for (i in 0 until 36) {
            val angle = Math.toRadians((i * 10.0) - 90.0)
            val level = levels[i].coerceIn(0.06f, 1f)
            val inner = outer * 0.73f
            val length = (5f + level * outer * 0.34f)
            val x1 = cx + cos(angle).toFloat() * inner
            val y1 = cy + sin(angle).toFloat() * inner
            val x2 = cx + cos(angle).toFloat() * (inner + length)
            val y2 = cy + sin(angle).toFloat() * (inner + length)
            paint.color = if (i % 3 == 0) 0xFF38D9F5.toInt() else 0xFF9B75FF.toInt()
            paint.strokeWidth = 3.2f * density
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(x1, y1, x2, y2, paint)
        }

        val radius = outer * 0.68f
        paint.color = 0xFF090910.toInt()
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = 0xFF292638.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        for (r in floatArrayOf(0.28f, 0.48f, 0.68f, 0.88f)) {
            canvas.drawCircle(cx, cy, radius * r, paint)
        }
        paint.style = Paint.Style.FILL
        canvas.save()
        rotation = (rotation + 0.8f) % 360f
        canvas.rotate(rotation, cx, cy)
        paint.color = 0xFF8B5CF6.toInt()
        canvas.drawCircle(cx, cy, radius * 0.16f, paint)
        paint.color = 0xFF38D9F5.toInt()
        canvas.drawCircle(cx, cy, radius * 0.055f, paint)
        paint.color = 0x55FFFFFF
        paint.strokeWidth = 2f * density
        canvas.drawLine(cx, cy - radius * 0.82f, cx, cy - radius * 0.30f, paint)
        canvas.restore()
        postInvalidateDelayed(24)
    }
}
