package com.sonicly.three

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

private data class MusicTrack(val id: Long, val title: String, val artist: String, val album: String, val uri: android.net.Uri)

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var tracks by mutableStateOf<List<MusicTrack>>(emptyList())
    private var currentTitle by mutableStateOf("Choose a song")
    private var currentArtist by mutableStateOf("Your music, your way")
    private var playing by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var tab by mutableStateOf("Songs")
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) scanMusic() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(17, 15, 25)
        window.navigationBarColor = android.graphics.Color.rgb(17, 15, 25)
        connectPlayback()
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) scanMusic() else permissionLauncher.launch(permission)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF110F19), surface = Color(0xFF1C1926), primary = Color(0xFFB69CFF), onBackground = Color(0xFFF6F2FF), onSurface = Color(0xFFF6F2FF))) {
                SoniclyHome(tracks, query, { query = it }, tab, { tab = it }, currentTitle, currentArtist, playing,
                    { playTrack(it) }, { controller?.let { p -> if (p.isPlaying) p.pause() else p.play() } },
                    { controller?.seekToPreviousMediaItem() }, { controller?.seekToNextMediaItem() }, { scanMusic() })
            }
        }
    }

    private fun connectPlayback() {
        val token = SessionToken(this, ComponentName(this, SoniclyPlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                val c = controllerFuture?.get() ?: return@addListener
                controller = c
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                    override fun onMediaMetadataChanged(metadata: MediaMetadata) {
                        currentTitle = metadata.title?.toString() ?: "Unknown title"
                        currentArtist = metadata.artist?.toString() ?: "Unknown artist"
                    }
                })
            } catch (_: Exception) { currentTitle = "Player unavailable" }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun scanMusic() {
        val found = mutableListOf<MusicTrack>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM)
        try {
            contentResolver.query(collection, columns, MediaStore.Audio.Media.IS_MUSIC + " != 0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC")?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    found += MusicTrack(id, cursor.getString(titleCol) ?: "Unknown title", cursor.getString(artistCol) ?: "Unknown artist",
                        cursor.getString(albumCol) ?: "Unknown album", ContentUris.withAppendedId(collection, id))
                }
            }
        } catch (_: SecurityException) { }
        tracks = found
    }

    private fun playTrack(track: MusicTrack) {
        val c = controller ?: return
        val queue = tracks.map { item ->
            MediaItem.Builder().setMediaId(item.id.toString()).setUri(item.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).setArtist(item.artist).setAlbumTitle(item.album).build()).build()
        }
        c.setMediaItems(queue, tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0), 0L)
        c.prepare()
        c.play()
        currentTitle = track.title
        currentArtist = track.artist
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun SoniclyHome(
    tracks: List<MusicTrack>, query: String, onQuery: (String) -> Unit, tab: String, onTab: (String) -> Unit,
    title: String, artist: String, playing: Boolean, onPlay: (MusicTrack) -> Unit, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, onScan: () -> Unit
) {
    val filtered = tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    val visibleTracks = when (tab) {
        "Albums" -> filtered.distinctBy { it.album }
        "Artists" -> filtered.distinctBy { it.artist }
        else -> filtered
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF110F19))) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF302344), Color(0xFF110F19)))).padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFB69CFF)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, null, tint = Color(0xFF171323), modifier = Modifier.size(27.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("SONICLY", color = Color(0xFFB69CFF), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Your sound. Your space.", color = Color(0xFFE8E0F5), fontSize = 12.sp)
                }
                IconButton(onClick = onScan) { Icon(Icons.Default.Refresh, "Rescan music", tint = Color.White) }
            }
            Spacer(Modifier.height(24.dp))
            Text("Good music,\nright here.", color = Color.White, fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(value = query, onValueChange = onQuery, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search songs, artists, albums") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true, shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFFB69CFF), unfocusedBorderColor = Color(0xFF51495F),
                    focusedContainerColor = Color(0xFF201B2A), unfocusedContainerColor = Color(0xFF201B2A)))
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Songs", "Albums", "Artists").forEach { item ->
                Surface(onClick = { onTab(item) }, shape = CircleShape, color = if (tab == item) Color(0xFFB69CFF) else Color(0xFF24202E)) {
                    Text(item, Modifier.padding(horizontal = 18.dp, vertical = 9.dp), color = if (tab == item) Color(0xFF171323) else Color(0xFFD8D0E4), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (tab == "Songs") "Your library" else "Browse " + tab.lowercase(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(if (tab == "Songs") filtered.size.toString() + " tracks on this device" else visibleTracks.size.toString() + " " + tab.lowercase() + " on this device", color = Color(0xFFAAA2B6), fontSize = 12.sp)
            }
            TextButton(onClick = onScan) { Text("SCAN", color = Color(0xFFB69CFF), fontWeight = FontWeight.Bold) }
        }
        if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.LibraryMusic, null, tint = Color(0xFFB69CFF), modifier = Modifier.size(54.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(if (tracks.isEmpty()) "Your music will appear here" else "No matches found", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(if (tracks.isEmpty()) "Allow audio access, then tap Scan to find songs stored on your phone." else "Try another title, artist or album.", color = Color(0xFFAAA2B6), fontSize = 13.sp)
                    if (tracks.isEmpty()) TextButton(onClick = onScan) { Text("SCAN PHONE", color = Color(0xFFB69CFF)) }
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(visibleTracks, key = { it.id }) { track ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Color(0xFF1D1A26)).clickable { onPlay(track) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF7556A7), Color(0xFF30283D)))), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.MusicNote, null, tint = Color.White)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (tab == "Albums") track.album else if (tab == "Artists") track.artist else track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (tab == "Albums") track.artist else if (tab == "Artists") filtered.count { it.artist == track.artist }.toString() + " tracks" else track.artist, color = Color(0xFFAAA2B6), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.PlayCircle, null, tint = Color(0xFFB69CFF), modifier = Modifier.size(27.dp))
                    }
                }
            }
        }
        Surface(color = Color(0xFF292334), tonalElevation = 8.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF6C518C)), contentAlignment = Alignment.Center) { Icon(Icons.Default.Album, null, tint = Color.White) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artist, color = Color(0xFFB8B0C4), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White) }
                IconButton(onClick = onToggle) { Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, "Play or pause", tint = Color(0xFFB69CFF), modifier = Modifier.size(34.dp)) }
                IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
            }
        }
    }
}
