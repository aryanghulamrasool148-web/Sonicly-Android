package com.sonicly.three

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Base64
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import androidx.core.content.ContextCompat
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin

@CapacitorPlugin(name = "SoniclyPlayback")
class SoniclyPlaybackPlugin : Plugin() {
    private var progressReceiver: BroadcastReceiver? = null
    private val localStreams = mutableMapOf<String, Pair<File, FileOutputStream>>()

    override fun load() {
        super.load()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != SoniclyPlaybackService.ACTION_PROGRESS) return
                val data = JSObject()
                data.put("position", intent.getLongExtra("position", 0L))
                data.put("duration", intent.getLongExtra("duration", 0L))
                data.put("playing", intent.getBooleanExtra("playing", false))
                data.put("mediaId", intent.getStringExtra("mediaId") ?: "")
                data.put("title", intent.getStringExtra("title") ?: "")
                data.put("artist", intent.getStringExtra("artist") ?: "")
                notifyListeners("playbackProgress", data)
            }
        }
        progressReceiver = receiver
        ContextCompat.registerReceiver(
            context, receiver,
            IntentFilter(SoniclyPlaybackService.ACTION_PROGRESS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    @PluginMethod
    fun play(call: PluginCall) {
        val url = call.getString("url")
        if (url.isNullOrBlank() || !(url.startsWith("https://") || url.startsWith("http://") || url.startsWith("file://") || url.startsWith("content://"))) {
            call.reject("The native player requires a valid HTTP, HTTPS, file, or content URI.")
            return
        }
        val intent = Intent(context, SoniclyPlaybackService::class.java).apply {
            action = SoniclyPlaybackService.ACTION_PLAY
            putExtra("url", url)
            putExtra("title", call.getString("title") ?: "Unknown title")
            putExtra("artist", call.getString("artist") ?: "Unknown artist")
            putExtra("artwork", call.getString("artwork") ?: "")
            val ids = call.getArray("queueIds")
            val urls = call.getArray("queueUrls")
            val titles = call.getArray("queueTitles")
            val artists = call.getArray("queueArtists")
            val artwork = call.getArray("queueArtwork")
            if (urls != null) {
                val idList = ArrayList<String>()
                val urlList = ArrayList<String>()
                val titleList = ArrayList<String>()
                val artistList = ArrayList<String>()
                val artworkList = ArrayList<String>()
                for (i in 0 until urls.length()) {
                    idList.add(ids?.optString(i, "") ?: "")
                    urlList.add(urls.optString(i, ""))
                    titleList.add(titles?.optString(i, "Unknown title") ?: "Unknown title")
                    artistList.add(artists?.optString(i, "Unknown artist") ?: "Unknown artist")
                    artworkList.add(artwork?.optString(i, "") ?: "")
                }
                putStringArrayListExtra("queueIds", idList)
                putStringArrayListExtra("queueUrls", urlList)
                putStringArrayListExtra("queueTitles", titleList)
                putStringArrayListExtra("queueArtists", artistList)
                putStringArrayListExtra("queueArtwork", artworkList)
                putExtra("queueIndex", call.getInt("queueIndex") ?: 0)
            }
        }
        try {
            ContextCompat.startForegroundService(context, intent)
            call.resolve()
        } catch (error: Exception) {
            call.reject("Could not start native playback: ${error.message}", error)
        }
    }

    @PluginMethod
    fun pause(call: PluginCall) {
        context.startService(Intent(context, SoniclyPlaybackService::class.java).setAction(SoniclyPlaybackService.ACTION_PAUSE))
        call.resolve()
    }

    @PluginMethod
    fun resume(call: PluginCall) {
        context.startService(Intent(context, SoniclyPlaybackService::class.java).setAction(SoniclyPlaybackService.ACTION_RESUME))
        call.resolve()
    }



    @PluginMethod
    fun beginLocalFile(call: PluginCall) {
        val id = call.getString("id")
        if (id.isNullOrBlank() || !id.matches(Regex("[A-Za-z0-9-]{1,80}"))) {
            call.reject("A valid local track ID is required.")
            return
        }
        try {
            val folder = File(context.filesDir, "sonicly-audio")
            if (!folder.exists() && !folder.mkdirs()) throw IllegalStateException("Could not create local audio folder")
            localStreams.remove(id)?.second?.close()
            val file = File(folder, "$id.audio")
            val stream = FileOutputStream(file, false)
            localStreams[id] = file to stream
            call.resolve()
        } catch (error: Exception) {
            call.reject("Could not prepare local audio: ${error.message}", error)
        }
    }

    @PluginMethod
    fun appendLocalFileChunk(call: PluginCall) {
        val id = call.getString("id")
        val encoded = call.getString("data")
        val stream = if (id != null) localStreams[id]?.second else null
        if (stream == null || encoded.isNullOrBlank()) {
            call.reject("Local audio transfer is not ready.")
            return
        }
        try {
            stream.write(Base64.decode(encoded, Base64.DEFAULT))
            call.resolve()
        } catch (error: Exception) {
            call.reject("Could not write local audio chunk: ${error.message}", error)
        }
    }

    @PluginMethod
    fun finishLocalFile(call: PluginCall) {
        val id = call.getString("id")
        val entry = if (id != null) localStreams.remove(id) else null
        if (entry == null) {
            call.reject("Local audio transfer was not found.")
            return
        }
        try {
            entry.second.flush()
            entry.second.close()
            val result = JSObject()
            result.put("uri", Uri.fromFile(entry.first).toString())
            call.resolve(result)
        } catch (error: Exception) {
            call.reject("Could not finish local audio file: ${error.message}", error)
        }
    }

    @PluginMethod
    fun setAudioEffects(call: PluginCall) {
        val json = call.getArray("values")
        val values = FloatArray(5) { index ->
            try { (json?.getDouble(index) ?: 0.0).toFloat() } catch (_: Exception) { 0f }
        }
        val intent = Intent(context, SoniclyPlaybackService::class.java).apply {
            action = SoniclyPlaybackService.ACTION_EFFECTS
            putExtra("values", values)
            putExtra("bassBoost", call.getBoolean("bassBoost") ?: false)
            putExtra("reverb", call.getString("reverb") ?: "Off")
        }
        context.startService(intent)
        call.resolve()
    }

    @PluginMethod
    fun seekTo(call: PluginCall) {
        val position = call.getLong("position")
        if (position == null || position < 0L) {
            call.reject("A non-negative position in milliseconds is required.")
            return
        }
        context.startService(Intent(context, SoniclyPlaybackService::class.java)
            .setAction(SoniclyPlaybackService.ACTION_SEEK).putExtra("position", position))
        call.resolve()
    }

    @PluginMethod
    fun stop(call: PluginCall) {
        context.startService(Intent(context, SoniclyPlaybackService::class.java).setAction(SoniclyPlaybackService.ACTION_STOP))
        call.resolve()
    }

    override fun handleOnDestroy() {
        progressReceiver?.let {
            try { context.unregisterReceiver(it) } catch (_: Exception) { }
        }
        progressReceiver = null
        localStreams.values.forEach { try { it.second.close() } catch (_: Exception) { } }
        localStreams.clear()
        super.handleOnDestroy()
    }
}
