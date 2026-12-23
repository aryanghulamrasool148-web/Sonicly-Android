package com.sonicly.three

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import android.content.ComponentName
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.media.audiofx.Equalizer
import android.media.audiofx.BassBoost
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.content.Intent
import android.util.Base64
import android.widget.Toast
import java.io.File
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONArray
import org.json.JSONObject

private data class MusicChapter(val title: String, val positionMs: Long)

private data class MusicTrack(val id: Long, val title: String, val artist: String, val album: String, val uri: android.net.Uri)

private val Ink = Color(0xFF0D0B13)
private var Panel = Color(0xFF1B1723)
private var Purple = Color(0xFFB99BFF)
private val Muted = Color(0xFFAAA2B5)

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var tracks by mutableStateOf<List<MusicTrack>>(emptyList())
    private var currentTitle by mutableStateOf("Choose a song")
    private var currentArtist by mutableStateOf("Your music, your way")
    private var currentTrackId by mutableStateOf(0L)
    private var trackArtworks by mutableStateOf<Map<Long, String>>(emptyMap())
    private var trackArtists by mutableStateOf<Map<Long, String>>(emptyMap())
    private var profileImageUri by mutableStateOf<String?>(null)
    private var pendingArtworkTrackId = 0L
    private var currentChapters by mutableStateOf<List<MusicChapter>>(emptyList())
    private var pendingExportPlaylist: String? = null
    private var pendingPlaylistImportIntent: Intent? = null
    private var playing by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var tab by mutableStateOf("Home")
    private var selectedPlaylist by mutableStateOf<String?>(null)
    private var showFullPlayer by mutableStateOf(false)
    private var showCreatePlaylist by mutableStateOf(false)
    private var newPlaylistName by mutableStateOf("")
    private var showAddToPlaylist by mutableStateOf<MusicTrack?>(null)
    private var playlists by mutableStateOf<Map<String, List<Long>>>(emptyMap())
    private var favorites by mutableStateOf<Set<Long>>(emptySet())
    private var recentlyPlayed by mutableStateOf<List<Long>>(emptyList())
    private var queueIds by mutableStateOf<List<Long>>(emptyList())
    private var eq by mutableStateOf<Equalizer?>(null)
    private var bass by mutableStateOf<BassBoost?>(null)
    private var reverb by mutableStateOf<PresetReverb?>(null)
    private var virtualizer by mutableStateOf<Virtualizer?>(null)
    private var eqAvailable by mutableStateOf(false)
    private var playbackPosition by mutableStateOf(0L)
    private var playbackDuration by mutableStateOf(0L)
    private var shuffleEnabled by mutableStateOf(false)
    private var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
    private var cloudToken by mutableStateOf("")
    private var cloudRefreshToken by mutableStateOf("")
    private var cloudEmail by mutableStateOf("")
    private var cloudMessage by mutableStateOf("Guest mode keeps your library on this phone.")
    private var cloudBusy by mutableStateOf(false)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private fun secureCloudPrefs() = EncryptedSharedPreferences.create(
        this,
        "sonicly_cloud_secure",
        MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val exportDocumentLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val onlyPlaylist = pendingExportPlaylist
        if (uri != null) {
            val tracksSnapshot = tracks.toList()
            val playlistsSnapshot = playlists.mapValues { it.value.toList() }
            val artistsSnapshot = trackArtists.toMap()
            val artworksSnapshot = trackArtworks.toMap()
            val favoritesSnapshot = favorites.toSet()
            val recentSnapshot = recentlyPlayed.toList()
            lifecycleScope.launch {
                try {
                    val packageJson = withContext(Dispatchers.IO) {
                        buildPlaylistBackup(onlyPlaylist, tracksSnapshot, playlistsSnapshot, artistsSnapshot, artworksSnapshot, favoritesSnapshot, recentSnapshot)
                    }
                    withContext(Dispatchers.IO) {
                        val output = contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalStateException("Could not open the selected backup location.")
                        output.use { it.write(packageJson.toByteArray(Charsets.UTF_8)) }
                    }
                    Toast.makeText(this@MainActivity, "Sonicly backup saved. Choose a friend or app to share the file.", Toast.LENGTH_LONG).show()
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Share Sonicly backup"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, e.message ?: "Could not create the Sonicly backup.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) scanMusic() }
    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            val savedUri = uri.toString()
            if (pendingArtworkTrackId > 0L) {
                trackArtworks = trackArtworks + (pendingArtworkTrackId to savedUri)
                saveArtworkMap()
                refreshPlayingArtwork(pendingArtworkTrackId)
            } else {
                profileImageUri = savedUri
                getSharedPreferences("sonicly_profile", MODE_PRIVATE).edit().putString("profile_photo", savedUri).apply()
            }
        }
    }

    private fun pickTrackArtwork(trackId: Long) {
        pendingArtworkTrackId = trackId
        imagePicker.launch(arrayOf("image/*"))
    }

    private fun pickProfilePhoto() {
        pendingArtworkTrackId = 0L
        imagePicker.launch(arrayOf("image/*"))
    }

    private fun saveArtworkMap() {
        val json = JSONObject()
        trackArtworks.forEach { (id, uri) -> json.put(id.toString(), uri) }
        getSharedPreferences("sonicly_library", MODE_PRIVATE).edit().putString("track_artworks", json.toString()).apply()
    }

    private fun refreshPlayingArtwork(trackId: Long) {
        val track = tracks.firstOrNull { it.id == trackId } ?: return
        if (currentTrackId == trackId) {
            currentTitle = track.title
            currentArtist = trackArtists[trackId]?.takeIf { it.isNotBlank() } ?: track.artist
        }
        val c = controller ?: return
        val replacement = buildMediaItem(track)
        for (index in 0 until c.mediaItemCount) {
            if (c.getMediaItemAt(index).mediaId == trackId.toString()) {
                // Replacing the media item refreshes the active MediaSession metadata
                // without restarting playback, including album art and artist name.
                c.replaceMediaItem(index, replacement)
            }
        }
    }

    private fun saveTrackArtist(trackId: Long, artistName: String) {
        val clean = artistName.trim().take(120)
        if (trackId <= 0L || clean.isBlank()) return
        trackArtists = trackArtists + (trackId to clean)
        val artistJson = JSONObject()
        trackArtists.forEach { (id, name) -> artistJson.put(id.toString(), name) }
        getSharedPreferences("sonicly_library", MODE_PRIVATE).edit().putString("track_artists", artistJson.toString()).apply()
        refreshPlayingArtwork(trackId)
    }

    private fun buildMediaItem(track: MusicTrack): MediaItem {
        val displayArtist = trackArtists[track.id]?.takeIf { it.isNotBlank() } ?: track.artist
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setDisplayTitle(track.title)
            .setArtist(displayArtist)
            .setAlbumTitle(track.album)
        val artworkUri = trackArtworks[track.id]
        if (!artworkUri.isNullOrBlank()) {
            try {
                val uri = android.net.Uri.parse(artworkUri)
                metadata.setArtworkUri(uri)
                val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bitmap != null) {
                    val maxSide = 512
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat())
                    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true) else bitmap
                    val bytes = ByteArrayOutputStream().use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                        out.toByteArray()
                    }
                    // MediaSession and the media notification can use the embedded bytes
                    // directly instead of relying only on a content URI.
                    metadata.setArtworkData(bytes, 3)
                    if (scaled !== bitmap) scaled.recycle()
                    bitmap.recycle()
                }
            } catch (_: Exception) { }
        }
        return MediaItem.Builder().setMediaId(track.id.toString()).setUri(track.uri).setMediaMetadata(metadata.build()).build()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(13, 11, 19)
        window.navigationBarColor = android.graphics.Color.rgb(13, 11, 19)
        loadCollections()
        profileImageUri = getSharedPreferences("sonicly_profile", MODE_PRIVATE).getString("profile_photo", null)
        val cloudPrefs = secureCloudPrefs()
        val legacyCloudPrefs = getSharedPreferences("sonicly_cloud", MODE_PRIVATE)
        if (!cloudPrefs.contains("access_token") && legacyCloudPrefs.contains("access_token")) {
            cloudPrefs.edit()
                .putString("access_token", legacyCloudPrefs.getString("access_token", ""))
                .putString("email", legacyCloudPrefs.getString("email", ""))
                .apply()
            legacyCloudPrefs.edit().clear().apply()
        }
        cloudToken = cloudPrefs.getString("access_token", "") ?: ""
        cloudRefreshToken = cloudPrefs.getString("refresh_token", "") ?: ""
        cloudEmail = cloudPrefs.getString("email", "") ?: ""
        connectPlayback()
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) scanMusic() else permissionLauncher.launch(permission)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Purple, onBackground = Color.White, onSurface = Color.White)) {
                SoniclyApp(
                    tracks, query, { query = it }, tab, { tab = it }, selectedPlaylist, { selectedPlaylist = it },
                    currentTitle, currentArtist, playing, currentTrackId, currentChapters, { name, timeMs -> addChapter(name, timeMs) }, { controller?.seekTo(it) }, favorites, playlists, recentlyPlayed, queueIds, showFullPlayer,
                    { playTrack(it) }, { togglePlayback() }, { controller?.seekToPreviousMediaItem() },
                    { controller?.seekToNextMediaItem() }, { scanMusic() }, { showFullPlayer = true },
                    { showFullPlayer = false }, { showCreatePlaylist = true }, { favorites = favorites + it.id; saveCollections() },
                    { favorites = favorites - it.id; saveCollections() }, { showAddToPlaylist = it },
                    { name -> createPlaylist(name) }, { name, track -> addToPlaylist(name, track) },
                    { name -> deletePlaylist(name) }, { name -> sharePlaylist(name) }, { queue, track -> playTrack(track, queue) },
                    playbackPosition, playbackDuration, { position -> controller?.seekTo(position) },
                    shuffleEnabled, { controller?.shuffleModeEnabled = !shuffleEnabled }, { controller?.repeatMode = when (repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }, repeatMode,
                    eqAvailable, { band, level -> applyEqualizer(band, level) }, { strength -> applyBass(strength) }, { preset -> applyReverb(preset) }, { strength -> applyVirtualizer(strength) },
                    cloudEmail, cloudToken, cloudMessage, cloudBusy,
                    { email, password, create -> authenticateCloud(email, password, create) }, { startGoogleOAuth() },
                    { uploadCloudBackup() }, { restoreCloudBackup() }, { logoutCloud() },
                    trackArtworks, trackArtists, profileImageUri, { pickTrackArtwork(it) }, { pickProfilePhoto() }, { id, name -> saveTrackArtist(id, name) },
                    { track, next -> enqueueTrack(track, next) }, { oldName, newName -> renamePlaylist(oldName, newName) }
                )
            }
        }
        handlePlaylistImportIntent(intent)
        handleSupabaseAuthIntent(intent)
        refreshSavedCloudSession()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePlaylistImportIntent(intent)
        handleSupabaseAuthIntent(intent)
    }

    private fun persistCloudSession(result: SoniclyCloud.AuthResult, openAccount: Boolean = true) {
        val access = result.token?.takeIf { it.isNotBlank() } ?: return
        cloudToken = access
        cloudRefreshToken = result.refreshToken?.takeIf { it.isNotBlank() } ?: cloudRefreshToken
        cloudEmail = result.email ?: cloudEmail
        secureCloudPrefs().edit()
            .putString("access_token", cloudToken)
            .putString("refresh_token", cloudRefreshToken)
            .putString("email", cloudEmail)
            .putLong("expires_at", result.expiresAt)
            .apply()
        cloudMessage = result.message
        if (openAccount) tab = "Account"
    }

    private fun refreshSavedCloudSession() {
        if (cloudRefreshToken.isBlank()) return
        lifecycleScope.launch {
            try {
                val renewed = SoniclyCloud.refreshSession(cloudRefreshToken)
                persistCloudSession(renewed, openAccount = false)
                cloudMessage = if (cloudEmail.isBlank()) "Your Sonicly account is connected." else "Welcome back, $cloudEmail."
            } catch (_: Exception) {
                cloudToken = ""
                cloudRefreshToken = ""
                cloudEmail = ""
                secureCloudPrefs().edit().clear().apply()
                cloudMessage = "Your saved session expired. Sign in again to use friends, messages and cloud backup."
            }
        }
    }

    private fun startGoogleOAuth() {
        try {
            val launch = SoniclyCloud.buildGoogleOAuthLaunch("sonicly://auth/callback")
            secureCloudPrefs().edit().putString("google_oauth_verifier", launch.codeVerifier).apply()
            cloudMessage = "Finish signing in with Google, then Sonicly will reopen automatically."
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(launch.authorizationUrl)))
        } catch (e: Exception) {
            cloudMessage = e.message ?: "Could not start Google sign-in."
        }
    }

    private fun handleSupabaseAuthIntent(incoming: Intent?) {
        val uri = incoming?.data ?: return
        if (uri.scheme != "sonicly" || uri.host != "auth" || uri.path != "/callback") return
        val error = uri.getQueryParameter("error_description")
            ?: uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            secureCloudPrefs().edit().remove("google_oauth_verifier").apply()
            cloudMessage = "Google sign-in was not completed: " + error.replace('+', ' ')
            cloudBusy = false
            tab = "Account"
            return
        }
        val code = uri.getQueryParameter("code")
        val verifier = secureCloudPrefs().getString("google_oauth_verifier", null)
        if (code.isNullOrBlank() || verifier.isNullOrBlank()) {
            cloudMessage = "The Google callback was incomplete. Please try signing in again."
            tab = "Account"
            return
        }
        lifecycleScope.launch {
            cloudBusy = true
            cloudMessage = "Finishing secure Google sign-in…"
            try {
                val result = SoniclyCloud.exchangeGoogleCode(code, verifier)
                persistCloudSession(result.copy(message = "Google account connected successfully."))
                cloudMessage = "You're signed in as $cloudEmail. Your Sonicly account is ready."
            } catch (e: Exception) {
                cloudMessage = e.message ?: "Google sign-in failed. Check the Google provider settings in Supabase."
                tab = "Account"
            } finally {
                secureCloudPrefs().edit().remove("google_oauth_verifier").apply()
                cloudBusy = false
            }
        }
    }

    private fun authenticateCloud(email: String, password: String, create: Boolean) {
        cloudBusy = true
        cloudMessage = if (create) "Creating account…" else "Signing in…"
        lifecycleScope.launch {
            try {
                val result = SoniclyCloud.authenticate(email, password, create)
                if (!result.token.isNullOrBlank()) {
                    persistCloudSession(result)
                    cloudMessage = "You're signed in as $cloudEmail. Your account is active."
                } else {
                    cloudMessage = result.message
                }
            } catch (e: Exception) { cloudMessage = e.message ?: "Cloud sign-in failed." }
            finally { cloudBusy = false }
        }
    }

    private fun uploadCloudBackup() {
        if (cloudToken.isBlank()) { cloudMessage = "Sign in first to use cloud backup."; return }
        cloudBusy = true
        cloudMessage = "Saving your library to the cloud…"
        fun trackJson(id: Long): JSONObject? {
            val track = tracks.firstOrNull { it.id == id } ?: return null
            return JSONObject().put("title", track.title).put("artist", track.artist).put("album", track.album)
        }
        val data = JSONObject()
            .put("playlists", JSONArray().also { array -> playlists.forEach { (name, ids) ->
                array.put(JSONObject().put("name", name).put("tracks", JSONArray().also { list -> ids.forEach { id -> trackJson(id)?.let { list.put(it) } } }))
            } })
            .put("favorites", JSONArray().also { list -> favorites.forEach { id -> trackJson(id)?.let { list.put(it) } } })
            .put("recently_played", JSONArray().also { list -> recentlyPlayed.forEach { id -> trackJson(id)?.let { list.put(it) } } })
        lifecycleScope.launch {
            try { cloudMessage = SoniclyCloud.uploadBackup(cloudToken, data) }
            catch (e: Exception) { cloudMessage = e.message ?: "Cloud backup failed." }
            finally { cloudBusy = false }
        }
    }

    private fun restoreCloudBackup() {
        if (cloudToken.isBlank()) { cloudMessage = "Sign in first to restore a backup."; return }
        cloudBusy = true
        cloudMessage = "Restoring your cloud library…"
        lifecycleScope.launch {
            try {
                val data = SoniclyCloud.downloadBackup(cloudToken)
                fun resolveTracks(array: JSONArray?): List<Long> {
                    if (array == null) return emptyList()
                    return (0 until array.length()).mapNotNull { index ->
                        val item = array.optJSONObject(index) ?: return@mapNotNull null
                        val title = item.optString("title")
                        val artist = item.optString("artist")
                        val album = item.optString("album")
                        tracks.firstOrNull { it.title == title && it.artist == artist && it.album == album }?.id
                    }
                }
                val restored = mutableMapOf<String, List<Long>>()
                val list = data.optJSONArray("playlists") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    restored[item.getString("name")] = resolveTracks(item.optJSONArray("tracks"))
                }
                playlists = restored
                favorites = resolveTracks(data.optJSONArray("favorites")).toSet()
                recentlyPlayed = resolveTracks(data.optJSONArray("recently_played")).distinct().take(100)
                saveCollections()
                cloudMessage = "Cloud library restored. Tracks are matched against music on this phone."
            } catch (e: Exception) { cloudMessage = e.message ?: "Cloud restore failed." }
            finally { cloudBusy = false }
        }
    }

    private fun logoutCloud() {
        val oldToken = cloudToken
        cloudBusy = true
        lifecycleScope.launch {
            try { SoniclyCloud.signOut(oldToken) } catch (_: Exception) { }
            cloudToken = ""
            cloudRefreshToken = ""
            cloudEmail = ""
            secureCloudPrefs().edit().clear().apply()
            cloudMessage = "Signed out. Your local music and playlists remain on this phone."
            cloudBusy = false
            tab = "Account"
        }
    }

    private fun sharePlaylist(name: String) {
        val onlyPlaylist = name.takeIf { it != "*" }
        pendingExportPlaylist = onlyPlaylist
        val safeName = (onlyPlaylist ?: "Sonicly-Library")
            .replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').ifBlank { "Sonicly-Library" }
        exportDocumentLauncher.launch(safeName + ".sonicly")
    }

    private fun buildPlaylistBackup(
        onlyPlaylist: String?,
        trackSnapshot: List<MusicTrack>,
        playlistsSnapshot: Map<String, List<Long>>,
        artistsSnapshot: Map<Long, String>,
        artworksSnapshot: Map<Long, String>,
        favoritesSnapshot: Set<Long>,
        recentSnapshot: List<Long>
    ): String {
        val chapterPrefs = getSharedPreferences("sonicly_chapters", MODE_PRIVATE)
        fun artworkBase64(trackId: Long): String? {
            val savedUri = artworksSnapshot[trackId] ?: return null
            return try {
                val bitmap = contentResolver.openInputStream(android.net.Uri.parse(savedUri))
                    ?.use { BitmapFactory.decodeStream(it) } ?: return null
                val maxSide = 640
                val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat())
                val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
                    bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1), true
                ) else bitmap
                val bytes = ByteArrayOutputStream().use { output ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 86, output)
                    output.toByteArray()
                }
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            } catch (_: Exception) { null }
        }
        fun trackJson(trackId: Long): JSONObject? {
            val track = trackSnapshot.firstOrNull { it.id == trackId } ?: return null
            val displayArtist = artistsSnapshot[trackId]?.takeIf { it.isNotBlank() } ?: track.artist
            val chaptersRaw = chapterPrefs.getString("track_" + trackId, "[]") ?: "[]"
            val chapters = try { JSONArray(chaptersRaw) } catch (_: Exception) { JSONArray() }
            val result = JSONObject()
                .put("title", track.title)
                .put("artist", displayArtist)
                .put("album", track.album)
                .put("chapters", chapters)
            artworkBase64(trackId)?.let { result.put("artwork_base64", it) }
            return result
        }
        val playlistNames = if (onlyPlaylist == null) playlistsSnapshot.keys.toList()
            else listOf(onlyPlaylist).filter { playlistsSnapshot.containsKey(it) }
        val playlistArray = JSONArray()
        playlistNames.forEach { playlistName ->
            val songArray = JSONArray()
            var coverArt: String? = null
            (playlistsSnapshot[playlistName] ?: emptyList()).forEach { id ->
                val song = trackJson(id) ?: return@forEach
                if (coverArt == null) coverArt = song.optString("artwork_base64").takeIf { it.isNotBlank() }
                songArray.put(song)
            }
            val playlistObject = JSONObject().put("name", playlistName).put("tracks", songArray)
            coverArt?.let { playlistObject.put("cover_artwork_base64", it) }
            playlistArray.put(playlistObject)
        }
        val favoritesArray = JSONArray()
        favoritesSnapshot.forEach { id -> trackJson(id)?.let { favoritesArray.put(it) } }
        val recentArray = JSONArray()
        recentSnapshot.forEach { id -> trackJson(id)?.let { recentArray.put(it) } }
        return JSONObject()
            .put("format", "sonicly.library.v1")
            .put("app", "Sonicly 3.0")
            .put("exported_at", System.currentTimeMillis())
            .put("playlists", playlistArray)
            .put("favorites", favoritesArray)
            .put("recently_played", recentArray)
            .toString(2)
    }

    private fun handlePlaylistImportIntent(incoming: Intent?) {
        if (incoming == null) return
        val uri = when (incoming.action) {
            Intent.ACTION_VIEW -> incoming.data
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                (incoming.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM) ?: incoming.clipData?.getItemAt(0)?.uri)
            }
            else -> null
        } ?: return
        val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        if (tracks.isEmpty() && ContextCompat.checkSelfPermission(this, audioPermission) != PackageManager.PERMISSION_GRANTED) {
            pendingPlaylistImportIntent = incoming
            Toast.makeText(this, "Allow music access so Sonicly can match the playlist to songs on this phone.", Toast.LENGTH_LONG).show()
            return
        }
        val trackSnapshot = tracks.toList()
        val artistSnapshot = trackArtists.toMap()
        val startingPlaylists = playlists.toMap()
        val startingArtists = trackArtists.toMap()
        val startingArtworks = trackArtworks.toMap()
        val startingFavorites = favorites.toSet()
        lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Sonicly could not read this backup file.")
                }
                val payload = JSONObject(raw)
                require(payload.optString("format") == "sonicly.library.v1") {
                    "This file is not a supported Sonicly playlist backup."
                }
                val restoredPlaylists = startingPlaylists.toMutableMap()
                val restoredArtists = startingArtists.toMutableMap()
                val restoredArtworks = startingArtworks.toMutableMap()
                val restoredFavorites = startingFavorites.toMutableSet()
                val importedNames = mutableListOf<String>()
                var missingTracks = 0
                var matchedTracks = 0
                var artworkIndex = 0
                val artworkFolder = File(filesDir, "playlist_import_artwork").apply { mkdirs() }
                val chapterPrefs = getSharedPreferences("sonicly_chapters", MODE_PRIVATE)

                fun findLocalTrack(item: JSONObject): MusicTrack? {
                    val wantedTitle = item.optString("title").trim()
                    val wantedArtist = item.optString("artist").trim()
                    val wantedAlbum = item.optString("album").trim()
                    if (wantedTitle.isBlank()) return null
                    return trackSnapshot.firstOrNull { track ->
                        track.title.trim().equals(wantedTitle, true) &&
                            (artistSnapshot[track.id] ?: track.artist).trim().equals(wantedArtist, true) &&
                            (wantedAlbum.isBlank() || track.album.trim().equals(wantedAlbum, true))
                    } ?: trackSnapshot.firstOrNull { track ->
                        track.title.trim().equals(wantedTitle, true) &&
                            (wantedAlbum.isBlank() || track.album.trim().equals(wantedAlbum, true))
                    }
                }
                fun restoreTrack(item: JSONObject): Long? {
                    val local = findLocalTrack(item)
                    if (local == null) { missingTracks++; return null }
                    matchedTracks++
                    val importedArtist = item.optString("artist").trim()
                    if (importedArtist.isNotBlank()) restoredArtists[local.id] = importedArtist
                    val encodedArtwork = item.optString("artwork_base64")
                    if (encodedArtwork.isNotBlank() && encodedArtwork.length <= 5_000_000) {
                        try {
                            val bytes = Base64.decode(encodedArtwork, Base64.DEFAULT)
                            val file = File(artworkFolder, "track_" + local.id + "_" + artworkIndex++ + ".jpg")
                            file.writeBytes(bytes)
                            restoredArtworks[local.id] = android.net.Uri.fromFile(file).toString()
                        } catch (_: Exception) { }
                    }
                    val chapters = item.optJSONArray("chapters")
                    if (chapters != null) {
                        val safeChapters = JSONArray()
                        for (index in 0 until chapters.length()) {
                            val chapter = chapters.optJSONObject(index) ?: continue
                            val chapterTitle = chapter.optString("title").trim().take(80)
                            val markerPosition = chapter.optLong("position_ms", -1L)
                            if (chapterTitle.isNotBlank() && markerPosition >= 0L) {
                                safeChapters.put(JSONObject().put("title", chapterTitle).put("position_ms", markerPosition))
                            }
                        }
                        chapterPrefs.edit().putString("track_" + local.id, safeChapters.toString()).apply()
                    }
                    return local.id
                }
                val playlistArray = payload.optJSONArray("playlists") ?: JSONArray()
                for (index in 0 until playlistArray.length()) {
                    val playlistObject = playlistArray.optJSONObject(index) ?: continue
                    val baseName = playlistObject.optString("name").trim().take(80).ifBlank { "Imported playlist" }
                    var safeName = baseName
                    var suffix = 2
                    while (restoredPlaylists.containsKey(safeName)) {
                        safeName = baseName + " (" + suffix + ")"
                        suffix++
                    }
                    val ids = mutableListOf<Long>()
                    val songs = playlistObject.optJSONArray("tracks") ?: JSONArray()
                    for (songIndex in 0 until songs.length()) {
                        val song = songs.optJSONObject(songIndex) ?: continue
                        restoreTrack(song)?.let { ids.add(it) }
                    }
                    restoredPlaylists[safeName] = ids.distinct()
                    importedNames.add(safeName)
                }
                val favoriteArray = payload.optJSONArray("favorites") ?: JSONArray()
                for (index in 0 until favoriteArray.length()) {
                    val item = favoriteArray.optJSONObject(index) ?: continue
                    findLocalTrack(item)?.let { restoredFavorites.add(it.id) }
                }
                withContext(Dispatchers.Main) {
                    playlists = restoredPlaylists
                    trackArtists = restoredArtists
                    trackArtworks = restoredArtworks
                    favorites = restoredFavorites
                    saveCollections()
                    saveArtworkMap()
                    if (importedNames.isNotEmpty()) {
                        selectedPlaylist = importedNames.first()
                        tab = "Playlists"
                    }
                    val message = "Imported " + importedNames.size + " playlist(s), matched " + matchedTracks +
                        " songs. " + missingTracks + " song entries were not found in this phone's music library."
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, e.message ?: "Could not import this Sonicly backup.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }


    private fun loadCollections() {
        val prefs = getSharedPreferences("sonicly_library", MODE_PRIVATE)
        favorites = prefs.getString("favorites", "")!!.split(",").filter { it.isNotBlank() }.mapNotNull { it.toLongOrNull() }.toSet()
        recentlyPlayed = prefs.getString("recently_played", "")!!.split(",").filter { it.isNotBlank() }.mapNotNull { it.toLongOrNull() }.distinct().take(100)
        val saved = mutableMapOf<String, List<Long>>()
        try {
            val json = JSONArray(prefs.getString("playlists", "[]"))
            for (i in 0 until json.length()) {
                val item = json.getJSONObject(i)
                val ids = item.getJSONArray("ids")
                saved[item.getString("name")] = (0 until ids.length()).mapNotNull { ids.optLong(it).takeIf { id -> id > 0L } }
            }
        } catch (_: Exception) { }
        playlists = saved
        trackArtworks = try {
            val artJson = JSONObject(prefs.getString("track_artworks", "{}") ?: "{}")
            buildMap {
                val keys = artJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val uri = artJson.optString(key)
                    key.toLongOrNull()?.let { id -> if (uri.isNotBlank()) put(id, uri) }
                }
            }
        } catch (_: Exception) { emptyMap() }
        trackArtists = try {
            val artistJson = JSONObject(prefs.getString("track_artists", "{}") ?: "{}")
            buildMap {
                val keys = artistJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val name = artistJson.optString(key).trim()
                    key.toLongOrNull()?.let { id -> if (name.isNotBlank()) put(id, name) }
                }
            }
        } catch (_: Exception) { emptyMap() }
    }

    private fun saveCollections() {
        val prefs = getSharedPreferences("sonicly_library", MODE_PRIVATE)
        val json = JSONArray()
        playlists.forEach { (name, ids) ->
            val item = JSONObject().put("name", name)
            val array = JSONArray()
            ids.forEach { array.put(it) }
            item.put("ids", array)
            json.put(item)
        }
        val artJson = JSONObject()
        trackArtworks.forEach { (id, uri) -> artJson.put(id.toString(), uri) }
        val artistJson = JSONObject()
        trackArtists.forEach { (id, name) -> artistJson.put(id.toString(), name) }
        prefs.edit().putString("playlists", json.toString()).putString("favorites", favorites.joinToString(","))
            .putString("recently_played", recentlyPlayed.joinToString(",")).putString("track_artworks", artJson.toString())
            .putString("track_artists", artistJson.toString()).apply()
    }

    private fun loadChapters(trackId: Long) {
        val raw = getSharedPreferences("sonicly_chapters", MODE_PRIVATE).getString("track_$trackId", "[]") ?: "[]"
        currentChapters = try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                MusicChapter(item.optString("title"), item.optLong("position_ms").coerceAtLeast(0L))
            }.sortedBy { it.positionMs }
        } catch (_: Exception) { emptyList() }
    }

    private fun addChapter(title: String, requestedPositionMs: Long) {
        val clean = title.trim().take(80)
        val id = currentTrackId
        if (clean.isBlank() || id <= 0L || requestedPositionMs < 0L) return
        val trackDuration = controller?.duration?.takeIf { it > 0L } ?: Long.MAX_VALUE
        val position = requestedPositionMs.coerceAtMost(trackDuration)
        currentChapters = (currentChapters + MusicChapter(clean, position)).sortedBy { it.positionMs }
        val array = JSONArray()
        currentChapters.forEach { array.put(JSONObject().put("title", it.title).put("position_ms", it.positionMs)) }
        getSharedPreferences("sonicly_chapters", MODE_PRIVATE).edit().putString("track_$id", array.toString()).apply()
    }

    private fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isNotEmpty() && !playlists.containsKey(clean)) {
            playlists = playlists + (clean to emptyList())
            saveCollections()
        }
    }

    private fun addToPlaylist(name: String, track: MusicTrack) {
        val ids = playlists[name] ?: emptyList()
        playlists = playlists + (name to (ids + track.id).distinct())
        saveCollections()
    }

    private fun renamePlaylist(oldName: String, newName: String) {
        val clean = newName.trim().take(80)
        if (clean.isBlank() || oldName == clean || playlists.containsKey(clean)) return
        val songs = playlists[oldName] ?: return
        playlists = playlists - oldName + (clean to songs)
        if (selectedPlaylist == oldName) selectedPlaylist = clean
        saveCollections()
    }

    private fun enqueueTrack(track: MusicTrack, next: Boolean = false) {
        val c = controller ?: return
        val insertionIndex = if (next && c.mediaItemCount > 0) {
            (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
        } else c.mediaItemCount
        c.addMediaItem(insertionIndex, buildMediaItem(track))
        queueIds = (0 until c.mediaItemCount).mapNotNull { index ->
            c.getMediaItemAt(index).mediaId.toLongOrNull()
        }
    }

    private fun deletePlaylist(name: String) {
        playlists = playlists - name
        if (selectedPlaylist == name) selectedPlaylist = null
        saveCollections()
    }

    private fun connectPlayback() {
        val token = SessionToken(this, ComponentName(this, SoniclyPlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                val c = controllerFuture?.get() ?: return@addListener
                controller = c
                attachAudioEffects(SoniclyAudioSession.id)
                lifecycleScope.launch {
                    while (true) {
                        playbackPosition = c.currentPosition.coerceAtLeast(0L)
                        playbackDuration = c.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET } ?: 0L
                        delay(500)
                    }
                }
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffleEnabled = shuffleModeEnabled }
                    override fun onRepeatModeChanged(repeatModeValue: Int) { repeatMode = repeatModeValue }
                    override fun onMediaMetadataChanged(metadata: MediaMetadata) {
                        currentTitle = metadata.title?.toString() ?: "Unknown title"
                        currentArtist = metadata.artist?.toString() ?: "Unknown artist"
                    }
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentTrackId = mediaItem?.mediaId?.toLongOrNull() ?: 0L
                        loadChapters(currentTrackId)
                    }
                })
            } catch (_: Exception) { currentTitle = "Player unavailable" }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun attachAudioEffects(sessionId: Int) {
        try {
            eq?.release(); bass?.release(); reverb?.release(); virtualizer?.release()
            eq = Equalizer(0, sessionId).apply {
                val prefs = getSharedPreferences("sonicly_audio", MODE_PRIVATE)
                for (band in 0 until numberOfBands.toInt()) {
                    val saved = prefs.getInt("band_$band", 0)
                    val range = bandLevelRange
                    setBandLevel(band.toShort(), saved.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
                enabled = true
            }
            bass = BassBoost(0, sessionId).apply { setStrength(getSharedPreferences("sonicly_audio", MODE_PRIVATE).getInt("bass", 0).coerceIn(0, 1000).toShort()); enabled = true }
            reverb = PresetReverb(0, sessionId).apply { preset = getSharedPreferences("sonicly_audio", MODE_PRIVATE).getInt("reverb", 0).toShort().coerceIn(0, 6); enabled = true }
            virtualizer = try {
                Virtualizer(0, sessionId).apply {
                    setStrength(getSharedPreferences("sonicly_audio", MODE_PRIVATE).getInt("virtualizer", 0).coerceIn(0, 1000).toShort())
                    enabled = true
                }
            } catch (_: Exception) { null }
            eqAvailable = true
        } catch (_: Exception) { eqAvailable = false }
    }

    private fun applyEqualizer(band: Int, level: Int) {
        try {
            val effect = eq ?: return
            if (band in 0 until effect.numberOfBands.toInt()) {
                val range = effect.bandLevelRange
                val safe = level.coerceIn(range[0].toInt(), range[1].toInt())
                effect.setBandLevel(band.toShort(), safe.toShort())
                getSharedPreferences("sonicly_audio", MODE_PRIVATE).edit().putInt("band_$band", safe).apply()
            }
        } catch (_: Exception) { }
    }

    private fun applyBass(strength: Int) {
        try { val safe = strength.coerceIn(0, 1000); bass?.setStrength(safe.toShort()); getSharedPreferences("sonicly_audio", MODE_PRIVATE).edit().putInt("bass", safe).apply() } catch (_: Exception) { }
    }

    private fun applyReverb(preset: Short) {
        try { val safe = preset.toInt().coerceIn(0, 6).toShort(); reverb?.preset = safe; getSharedPreferences("sonicly_audio", MODE_PRIVATE).edit().putInt("reverb", safe.toInt()).apply() } catch (_: Exception) { }
    }

    private fun applyVirtualizer(strength: Int) {
        try {
            val safe = strength.coerceIn(0, 1000)
            virtualizer?.setStrength(safe.toShort())
            getSharedPreferences("sonicly_audio", MODE_PRIVATE).edit().putInt("virtualizer", safe).apply()
        } catch (_: Exception) { }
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
        pendingPlaylistImportIntent?.let { queuedIntent ->
            pendingPlaylistImportIntent = null
            handlePlaylistImportIntent(queuedIntent)
        }
    }

    private fun playTrack(track: MusicTrack, queueTracks: List<MusicTrack> = tracks) {
        val c = controller ?: return
        queueIds = queueTracks.map { it.id }
        currentTrackId = track.id
        loadChapters(track.id)
        recentlyPlayed = (listOf(track.id) + recentlyPlayed.filterNot { it == track.id }).take(100)
        saveCollections()
        val queue = queueTracks.map { item -> buildMediaItem(item) }
        c.setMediaItems(queue, queueTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0), 0L)
        c.prepare()
        c.play()
        currentTitle = track.title
        currentArtist = trackArtists[track.id]?.takeIf { it.isNotBlank() } ?: track.artist
    }

    private fun togglePlayback() {
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        try { eq?.release(); bass?.release(); reverb?.release(); virtualizer?.release() } catch (_: Exception) { }
        super.onDestroy()
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SoniclyApp(
    tracks: List<MusicTrack>, query: String, onQuery: (String) -> Unit, tab: String, onTab: (String) -> Unit,
    selectedPlaylist: String?, onSelectedPlaylist: (String?) -> Unit, title: String, artist: String, playing: Boolean,
    trackId: Long, chapters: List<MusicChapter>, onAddChapter: (String, Long) -> Unit, onSeekChapter: (Long) -> Unit,
    favorites: Set<Long>, playlists: Map<String, List<Long>>, recentlyPlayed: List<Long>, queueIds: List<Long>, fullPlayer: Boolean,
    onPlay: (MusicTrack) -> Unit, onToggle: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit, onScan: () -> Unit,
    onOpenPlayer: () -> Unit, onClosePlayer: () -> Unit, onCreatePlaylist: () -> Unit,
    onFavorite: (MusicTrack) -> Unit, onUnfavorite: (MusicTrack) -> Unit, onAdd: (MusicTrack) -> Unit,
    onCreate: (String) -> Unit, onAddToPlaylist: (String, MusicTrack) -> Unit, onDeletePlaylist: (String) -> Unit, onSharePlaylist: (String) -> Unit,
    onPlayChosen: (List<MusicTrack>, MusicTrack) -> Unit, position: Long, duration: Long, onSeek: (Long) -> Unit, shuffleEnabled: Boolean, onShuffle: () -> Unit, onRepeat: () -> Unit, repeatMode: Int, eqAvailable: Boolean,
    onEqBand: (Int, Int) -> Unit, onBass: (Int) -> Unit, onReverb: (Short) -> Unit, onVirtualizer: (Int) -> Unit,
    cloudEmail: String, cloudToken: String, cloudMessage: String, cloudBusy: Boolean,
    onCloudAuth: (String, String, Boolean) -> Unit, onGoogleAuth: () -> Unit, onCloudUpload: () -> Unit, onCloudRestore: () -> Unit, onCloudLogout: () -> Unit,
    trackArtworks: Map<Long, String>, trackArtists: Map<Long, String>, profileImageUri: String?,
    onPickTrackArtwork: (Long) -> Unit, onPickProfilePhoto: () -> Unit, onSaveTrackArtist: (Long, String) -> Unit,
    onQueueTrack: (MusicTrack, Boolean) -> Unit, onRenamePlaylist: (String, String) -> Unit
) {
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences("sonicly_display", Context.MODE_PRIVATE) }
    var screenScale by remember { mutableFloatStateOf(uiPrefs.getFloat("screen_scale", 0.88f).coerceIn(0.75f, 1f)) }
    var accentHue by remember { mutableFloatStateOf(uiPrefs.getFloat("accent_hue", 270f)) }
    var accentSaturation by remember { mutableFloatStateOf(uiPrefs.getFloat("accent_sat", 0.38f)) }
    var accentBrightness by remember { mutableFloatStateOf(uiPrefs.getFloat("accent_bright", 0.96f)) }
    var surfaceHue by remember { mutableFloatStateOf(uiPrefs.getFloat("surface_hue", 270f)) }
    var surfaceSaturation by remember { mutableFloatStateOf(uiPrefs.getFloat("surface_sat", 0.32f)) }
    var surfaceBrightness by remember { mutableFloatStateOf(uiPrefs.getFloat("surface_bright", 0.12f)) }
    var settingsSection by remember { mutableStateOf("Overview") }
    var privateProfile by remember { mutableStateOf(uiPrefs.getBoolean("private_profile", false)) }
    var friendRequestAlerts by remember { mutableStateOf(uiPrefs.getBoolean("friend_alerts", true)) }
    var chatMediaAutoLoad by remember { mutableStateOf(uiPrefs.getBoolean("chat_media_auto", false)) }
    val accentColor = Color.hsv(accentHue, accentSaturation, accentBrightness)
    val surfaceColor = Color.hsv(surfaceHue, surfaceSaturation, surfaceBrightness)
    val baseDensity = LocalDensity.current
    SideEffect { Purple = accentColor; Panel = surfaceColor }
    CompositionLocalProvider(LocalDensity provides Density(baseDensity.density * screenScale, baseDensity.fontScale)) {
    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = surfaceColor, primary = accentColor, onBackground = Color.White, onSurface = Color.White)) {
    var createDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var addDialogTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var editArtistTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var artistNameInput by remember { mutableStateOf("") }
    var playlistMenuName by remember { mutableStateOf<String?>(null) }
    var showRenamePlaylistDialog by remember { mutableStateOf(false) }
    var renamePlaylistOriginal by remember { mutableStateOf("") }
    var renamePlaylistInput by remember { mutableStateOf("") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedTrackIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showSelectedAddDialog by remember { mutableStateOf(false) }
    var accountEmailInput by remember { mutableStateOf(cloudEmail) }
    var accountPasswordInput by remember { mutableStateOf("") }
    var accountModeCreate by remember { mutableStateOf(false) }
    LaunchedEffect(cloudEmail) { if (cloudEmail.isNotBlank()) accountEmailInput = cloudEmail }
    val current = tracks.firstOrNull { it.title == title && it.artist == artist }
    val filtered = tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    val playlistTracks = selectedPlaylist?.let { name -> tracks.filter { it.id in (playlists[name] ?: emptyList()) } }
    val shown = when {
        tab == "Favorites" -> tracks.filter { it.id in favorites }
        tab == "Recently" -> recentlyPlayed.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
        tab == "Queue" -> queueIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
        tab == "Playlists" && selectedPlaylist != null -> playlistTracks ?: emptyList()
        tab == "Albums" -> filtered.distinctBy { it.album }
        tab == "Artists" -> filtered.distinctBy { it.artist }
        else -> filtered
    }

    if (createDialog) {
        AlertDialog(onDismissRequest = { createDialog = false }, title = { Text("New playlist") },
            text = { OutlinedTextField(value = playlistName, onValueChange = { playlistName = it }, label = { Text("Playlist name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { onCreate(playlistName); playlistName = ""; createDialog = false }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { createDialog = false }) { Text("Cancel") } })
    }
    if (showRenamePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showRenamePlaylistDialog = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(
                value = renamePlaylistInput,
                onValueChange = { renamePlaylistInput = it.take(80) },
                singleLine = true,
                label = { Text("Playlist name") }
            ) },
            confirmButton = {
                TextButton(enabled = renamePlaylistInput.isNotBlank(), onClick = {
                    onRenamePlaylist(renamePlaylistOriginal, renamePlaylistInput)
                    showRenamePlaylistDialog = false
                }) { Text("Save name") }
            },
            dismissButton = { TextButton(onClick = { showRenamePlaylistDialog = false }) { Text("Cancel") } }
        )
    }
    if (showSelectedAddDialog) {
        AlertDialog(onDismissRequest = { showSelectedAddDialog = false }, title = { Text("Add selected songs") },
            text = { Column { if (playlists.isEmpty()) Text("Create a playlist first.") else playlists.keys.forEach { name -> TextButton(onClick = {
                selectedTrackIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }.forEach { onAddToPlaylist(name, it) }
                selectedTrackIds = emptySet(); selectionMode = false; showSelectedAddDialog = false
            }) { Text(name) } } } },
            confirmButton = { TextButton(onClick = { showSelectedAddDialog = false }) { Text("Close") } })
    }
    if (addDialogTrack != null) {
        val trackForOptions = addDialogTrack!!
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { addDialogTrack = null },
            sheetState = sheetState,
            containerColor = Color(0xFF211B2B),
            contentColor = Color.White,
            dragHandle = { BottomSheetDefaults.DragHandle(color = Muted) }
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 19.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    LocalArtwork(trackArtworks[trackForOptions.id], Modifier.size(58.dp).clip(RoundedCornerShape(13.dp)), Icons.Default.MusicNote)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(trackForOptions.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(trackArtists[trackForOptions.id] ?: trackForOptions.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(trackForOptions.album, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { addDialogTrack = null }) { Icon(Icons.Default.Close, "Close song options", tint = Muted) }
                }
                Divider(color = Color(0xFF40364F))
                SheetSongAction(Icons.Default.SkipNext, "Play next", "Play this track after the current song") {
                    onQueueTrack(trackForOptions, true); addDialogTrack = null
                }
                SheetSongAction(Icons.Default.PlaylistAdd, "Add to queue", "Place it at the end of the current queue") {
                    onQueueTrack(trackForOptions, false); addDialogTrack = null
                }
                SheetSongAction(Icons.Default.Share, "Share song", "Share the audio file link and track details") {
                    try {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "audio/*"
                            putExtra(Intent.EXTRA_STREAM, trackForOptions.uri)
                            putExtra(Intent.EXTRA_SUBJECT, trackForOptions.title)
                            putExtra(Intent.EXTRA_TEXT, trackForOptions.title + " — " + (trackArtists[trackForOptions.id] ?: trackForOptions.artist))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share song"))
                    } catch (_: Exception) { }
                    addDialogTrack = null
                }
                SheetSongAction(Icons.Default.FavoriteBorder, "Add to favourites", "Save this song in your favourites") {
                    if (!favorites.contains(trackForOptions.id)) onFavorite(trackForOptions)
                    addDialogTrack = null
                }
                SheetSongAction(Icons.Default.Image, if (trackArtworks.containsKey(trackForOptions.id)) "Change song artwork" else "Add song artwork", "Choose a picture for this track") {
                    onPickTrackArtwork(trackForOptions.id); addDialogTrack = null
                }
                SheetSongAction(Icons.Default.Edit, "Edit artist name", "Change how the artist appears in Sonicly") {
                    artistNameInput = trackArtists[trackForOptions.id] ?: trackForOptions.artist.takeUnless { it == "<unknown>" || it == "Unknown artist" }.orEmpty()
                    editArtistTrack = trackForOptions
                    addDialogTrack = null
                }
                SheetSongAction(Icons.Default.Checklist, "Select multiple songs", "Enter multi-select mode to edit a group") {
                    selectionMode = true
                    selectedTrackIds = setOf(trackForOptions.id)
                    addDialogTrack = null
                }
                Text("ADD TO PLAYLIST", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 9.dp, bottom = 2.dp))
                if (playlists.isEmpty()) {
                    Text("Create a playlist first from the Playlists tab.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    playlists.keys.forEach { playlistName ->
                        SheetSongAction(Icons.Default.QueueMusic, playlistName, "Add this song to the playlist") {
                            onAddToPlaylist(playlistName, trackForOptions)
                            addDialogTrack = null
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (editArtistTrack != null) {
        val editingTrack = editArtistTrack!!
        AlertDialog(
            onDismissRequest = { editArtistTrack = null },
            title = { Text("Edit artist name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(editingTrack.title, color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = artistNameInput,
                        onValueChange = { artistNameInput = it.take(120) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Artist name") },
                        placeholder = { Text("Enter artist or performer") }
                    )
                    Text("This changes the name shown in Sonicly and in the playback notification. Your original audio file is not modified.", color = Muted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = artistNameInput.isNotBlank(), onClick = {
                    onSaveTrackArtist(editingTrack.id, artistNameInput)
                    editArtistTrack = null
                }) { Text("Save artist") }
            },
            dismissButton = { TextButton(onClick = { editArtistTrack = null }) { Text("Cancel") } }
        )
    }

    if (!fullPlayer && tab == "Settings") {
        Column(Modifier.fillMaxSize().background(Ink).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Settings", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { onTab("Home") }) { Icon(Icons.Default.Close, "Close settings", tint = Muted) }
            }
            if (settingsSection != "Overview") {
                TextButton(onClick = { settingsSection = "Overview" }) { Icon(Icons.Default.ArrowBack, null); Text("All settings") }
            }
            when (settingsSection) {
                "Overview" -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(
                        "Profile settings" to "Profile photo, account and identity",
                        "App settings" to "Screen size, colors and appearance",
                        "Playback & songs" to "Equalizer, track actions and queue controls",
                        "Friends & chat settings" to "Privacy, requests and chat media"
                    ).forEach { (name, detail) ->
                        Surface(color = Panel, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().clickable { settingsSection = name }) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(when (name) { "Profile settings" -> Icons.Default.Person; "App settings" -> Icons.Default.Palette; "Playback & songs" -> Icons.Default.GraphicEq; else -> Icons.Default.People }, null, tint = Purple, modifier = Modifier.size(26.dp))
                                Spacer(Modifier.width(13.dp))
                                Column(Modifier.weight(1f)) { Text(name, color = Color.White, fontWeight = FontWeight.SemiBold); Text(detail, color = Muted, fontSize = 12.sp) }
                                Icon(Icons.Default.ChevronRight, null, tint = Muted)
                            }
                        }
                    }
                }
                "Profile settings" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LocalArtwork(profileImageUri, Modifier.size(76.dp).clip(CircleShape), Icons.Default.Person)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (cloudEmail.isBlank()) "Local profile" else cloudEmail, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Your profile picture appears on the Home screen.", color = Muted, fontSize = 12.sp)
                        }
                    }
                    Button(onClick = onPickProfilePhoto) { Icon(Icons.Default.AddAPhoto, null); Spacer(Modifier.width(8.dp)); Text("Change profile picture") }
                    Surface(color = Panel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Sonicly account", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(if (cloudEmail.isBlank()) "Guest mode · Your local library stays on this phone." else "Signed in as $cloudEmail", color = Muted, fontSize = 12.sp)
                            TextButton(onClick = { onTab("Account") }) { Text(if (cloudEmail.isBlank()) "Sign in or create account" else "Manage account") }
                        }
                    }
                }
                "Playback & songs" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = Panel, shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Song actions", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Open a song’s three-dot menu to play it next, add it to the queue, change its artwork, edit its artist name, or add it to a playlist.", color = Muted, fontSize = 12.sp)
                        }
                    }
                    Surface(color = Panel, shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Audio laboratory", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("The five-band equalizer, bass boost and reverb are available from the Graphic EQ button on the full player.", color = Muted, fontSize = 12.sp)
                            Button(onClick = onOpenPlayer, enabled = title != "Choose a song") {
                                Icon(Icons.Default.GraphicEq, null); Spacer(Modifier.width(8.dp)); Text("Open player")
                            }
                        }
                    }
                    Text("Queue changes apply to the current playback session. Playlist names and membership are saved on this phone.", color = Muted, fontSize = 11.sp)
                }
                "App settings" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = Panel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Screen size adjustment", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Compact  ←  ${(screenScale * 100).toInt()}%  →  Larger", color = Muted, fontSize = 12.sp)
                            Slider(value = screenScale, onValueChange = { screenScale = it; uiPrefs.edit().putFloat("screen_scale", it).apply() }, valueRange = 0.75f..1f)
                        }
                    }
                    Surface(color = Panel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Primary palette", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(8.dp)).background(accentColor))
                            Text("Hue", color = Muted, fontSize = 11.sp)
                            Slider(value = accentHue, onValueChange = { accentHue = it; uiPrefs.edit().putFloat("accent_hue", it).apply() }, valueRange = 0f..360f)
                            Text("Saturation", color = Muted, fontSize = 11.sp)
                            Slider(value = accentSaturation, onValueChange = { accentSaturation = it; uiPrefs.edit().putFloat("accent_sat", it).apply() }, valueRange = 0f..1f)
                            Text("Brightness", color = Muted, fontSize = 11.sp)
                            Slider(value = accentBrightness, onValueChange = { accentBrightness = it; uiPrefs.edit().putFloat("accent_bright", it).apply() }, valueRange = 0.2f..1f)
                        }
                    }
                    Surface(color = Panel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Secondary palette · panels", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(8.dp)).background(surfaceColor))
                            Text("Hue", color = Muted, fontSize = 11.sp)
                            Slider(value = surfaceHue, onValueChange = { surfaceHue = it; uiPrefs.edit().putFloat("surface_hue", it).apply() }, valueRange = 0f..360f)
                            Text("Saturation", color = Muted, fontSize = 11.sp)
                            Slider(value = surfaceSaturation, onValueChange = { surfaceSaturation = it; uiPrefs.edit().putFloat("surface_sat", it).apply() }, valueRange = 0f..1f)
                            Text("Brightness", color = Muted, fontSize = 11.sp)
                            Slider(value = surfaceBrightness, onValueChange = { surfaceBrightness = it; uiPrefs.edit().putFloat("surface_bright", it).apply() }, valueRange = 0.04f..0.4f)
                        }
                    }
                    Text("Both colors are continuously adjustable, not limited to preset swatches.", color = Muted, fontSize = 12.sp)
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Friends & chat settings", color = Color.White, fontWeight = FontWeight.Bold)
                    Surface(color = Panel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("Private profile", color = Color.White); Text("Limit profile visibility to accepted friends.", color = Muted, fontSize = 11.sp) }
                                Switch(checked = privateProfile, onCheckedChange = { privateProfile = it; uiPrefs.edit().putBoolean("private_profile", it).apply() })
                            }
                            Divider(color = Color(0xFF3B3347))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("Friend request alerts", color = Color.White); Text("Show alerts for new invitations.", color = Muted, fontSize = 11.sp) }
                                Switch(checked = friendRequestAlerts, onCheckedChange = { friendRequestAlerts = it; uiPrefs.edit().putBoolean("friend_alerts", it).apply() })
                            }
                            Divider(color = Color(0xFF3B3347))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("Load chat media automatically", color = Color.White); Text("Use less data by keeping this off.", color = Muted, fontSize = 11.sp) }
                                Switch(checked = chatMediaAutoLoad, onCheckedChange = { chatMediaAutoLoad = it; uiPrefs.edit().putBoolean("chat_media_auto", it).apply() })
                            }
                        }
                    }
                    Text("These preferences are stored on this phone. They do not yet change server-side friend visibility or media-fetch rules.", color = Muted, fontSize = 11.sp)
                }
            }
        }
    } else if (!fullPlayer && tab == "Account") {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF30233E), Ink))).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onTab("Home") }) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text("Your Sonicly account", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Secure sign-in · Friends · Sync & backup", color = Muted, fontSize = 11.sp)
                }
            }
            if (cloudToken.isNotBlank()) {
                Surface(
                    color = Color(0xFF1B2A24),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF284A39)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.VerifiedUser, null, tint = Color(0xFF9BE3B3), modifier = Modifier.size(28.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("ACCOUNT CONNECTED", color = Color(0xFF9BE3B3), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
                                Text("You're signed in", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF9BE3B3), modifier = Modifier.size(24.dp))
                        }
                        Text(cloudEmail, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Your account is active. Friends and cloud backup use this signed-in identity.", color = Color(0xFFC7D8CE), fontSize = 12.sp)
                    }
                }
                Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Sonicly Cloud", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Back up playlists and library data, or restore them on this phone.", color = Muted, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Button(enabled = !cloudBusy, onClick = onCloudUpload, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.CloudUpload, null); Spacer(Modifier.width(6.dp)); Text("Back up")
                            }
                            OutlinedButton(enabled = !cloudBusy, onClick = onCloudRestore, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.CloudDownload, null); Spacer(Modifier.width(6.dp)); Text("Restore")
                            }
                        }
                    }
                }
                OutlinedButton(enabled = !cloudBusy, onClick = onCloudLogout, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Logout, null); Spacer(Modifier.width(8.dp)); Text("Sign out")
                }
            } else {
                Surface(
                    color = Panel,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(58.dp).clip(RoundedCornerShape(18.dp))
                                .background(Brush.linearGradient(listOf(Purple, Color(0xFF7654B5)))),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.GraphicEq, null, tint = Ink, modifier = Modifier.size(34.dp)) }
                        Text("Music follows your account", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("Sign in to connect with friends, send messages and keep your Sonicly backup with you.", color = Muted, fontSize = 13.sp)
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !cloudBusy, onClick = onGoogleAuth)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                Text("G", color = Color(0xFF4285F4), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.width(12.dp))
                                Text("Continue with Google", color = Color(0xFF222222), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Divider(Modifier.weight(1f), color = Color(0xFF51495F))
                            Text("  OR WITH EMAIL  ", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Divider(Modifier.weight(1f), color = Color(0xFF51495F))
                        }
                        OutlinedTextField(
                            value = accountEmailInput,
                            onValueChange = { accountEmailInput = it.trim().take(160) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Email address") },
                            leadingIcon = { Icon(Icons.Default.Email, null) }
                        )
                        OutlinedTextField(
                            value = accountPasswordInput,
                            onValueChange = { accountPasswordInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            leadingIcon = { Icon(Icons.Default.Lock, null) }
                        )
                        Button(
                            enabled = !cloudBusy && accountEmailInput.contains("@") && accountPasswordInput.length >= 6,
                            onClick = {
                                onCloudAuth(accountEmailInput.trim(), accountPasswordInput, accountModeCreate)
                                accountPasswordInput = ""
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (accountModeCreate) "Create Sonicly account" else "Sign in")
                        }
                        TextButton(
                            onClick = { accountModeCreate = !accountModeCreate },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(if (accountModeCreate) "Already have an account? Sign in" else "New to Sonicly? Create an account")
                        }
                        Text("Your music files remain on your phone. Account sign-in connects your profile and cloud features.", color = Muted, fontSize = 11.sp)
                    }
                }
            }
            if (cloudBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (cloudMessage.isNotBlank()) {
                Surface(color = Color(0xFF211B2B), shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(cloudMessage, color = if (cloudToken.isNotBlank()) Color(0xFF9BE3B3) else Purple, fontSize = 12.sp, modifier = Modifier.padding(13.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    } else if (!fullPlayer && tab == "Profile") {
        Column(Modifier.fillMaxSize().background(Ink).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Profile settings", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { onTab("Home") }) { Icon(Icons.Default.Close, "Close profile", tint = Muted) }
            }
            LocalArtwork(profileImageUri, Modifier.size(108.dp).clip(CircleShape).align(Alignment.CenterHorizontally), Icons.Default.Person)
            Button(onClick = onPickProfilePhoto, modifier = Modifier.align(Alignment.CenterHorizontally)) { Icon(Icons.Default.AddAPhoto, null); Spacer(Modifier.width(8.dp)); Text("Change profile picture") }
            Surface(color = Panel, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Account", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(if (cloudEmail.isBlank()) "Guest mode" else cloudEmail, color = Muted, fontSize = 13.sp)
                    TextButton(onClick = { onTab("Account") }) { Text("Profile and account settings") }
                }
            }
            TextButton(onClick = { onTab("Settings") }) { Icon(Icons.Default.Settings, null); Text("More settings") }
        }
    } else if (!fullPlayer && tab == "Social") {
        SoniclySocialCenter(cloudToken, cloudEmail, { onTab("Home") }, { onTab("Account") })
    } else {
    Column(Modifier.fillMaxSize().background(Ink)) {
        if (fullPlayer) {
            FullPlayer(title, artist, playing, onToggle, onPrevious, onNext, onClosePlayer, position, duration, onSeek, shuffleEnabled, onShuffle, onRepeat, repeatMode, eqAvailable, onEqBand, onBass, onReverb, onVirtualizer, chapters, onAddChapter, onSeekChapter, cloudToken, trackId, trackArtworks[trackId])
        } else {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF38254D), Ink))).padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Purple), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.GraphicEq, null, tint = Ink, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("SONICLY", color = Purple, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                        Text("Music that moves with you", color = Color(0xFFE7DDF4), fontSize = 12.sp)
                    }
                    IconButton(onClick = { onTab("Profile") }) {
                        LocalArtwork(profileImageUri, Modifier.size(38.dp).clip(CircleShape), Icons.Default.Person)
                    }
                    IconButton(onClick = { onTab("Account") }) { Icon(Icons.Default.Cloud, "Sonicly account", tint = Purple) }
                    IconButton(onClick = onScan) { Icon(Icons.Default.Refresh, "Rescan", tint = Color.White) }
                }
                Spacer(Modifier.height(20.dp))
                Text(when (tab) { "Home" -> "Your sound.\nYour space."; "Favorites" -> "Your favorites"; "Recently" -> "Recently played"; "Playlists" -> selectedPlaylist ?: "Your playlists"; else -> "Explore your music" },
                    color = Color.White, fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(value = query, onValueChange = onQuery, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search songs, artists, albums") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true, shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Purple, unfocusedBorderColor = Color(0xFF51495F),
                        focusedContainerColor = Color(0xFF201B2A), unfocusedContainerColor = Color(0xFF201B2A)))
            }
            if (tab == "Home") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    listOf("Songs", "Albums", "Artists").forEach { item ->
                        FilterChip(selected = (item == "Songs" && selectedPlaylist == null) || tab == item, onClick = { onTab(item); onSelectedPlaylist(null) }, label = { Text(item) })
                    }
                }
            }
            if (tab == "Playlists" && selectedPlaylist == null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("YOUR COLLECTIONS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onSharePlaylist("*") }) { Icon(Icons.Default.Backup, null); Text("BACKUP ALL") }
                    TextButton(onClick = { createDialog = true }) { Icon(Icons.Default.Add, null); Text("CREATE") }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    items(playlists.keys.toList()) { name ->
                        val coverTrack = tracks.firstOrNull { it.id in (playlists[name] ?: emptyList()) }
                        Surface(color = Panel, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Row(
                                Modifier.fillMaxWidth().clickable { onSelectedPlaylist(name) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LocalArtwork(coverTrack?.let { trackArtworks[it.id] }, Modifier.size(64.dp).clip(RoundedCornerShape(11.dp)), Icons.Default.QueueMusic)
                                Spacer(Modifier.width(13.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${playlists[name]?.size ?: 0} songs · Playlist", color = Muted, fontSize = 12.sp)
                                }
                                Box {
                                    IconButton(onClick = { playlistMenuName = name }) { Icon(Icons.Default.MoreVert, "Playlist settings", tint = Color.White) }
                                    DropdownMenu(expanded = playlistMenuName == name, onDismissRequest = { playlistMenuName = null }) {
                                        DropdownMenuItem(text = { Text("Rename playlist") }, onClick = {
                                            renamePlaylistOriginal = name
                                            renamePlaylistInput = name
                                            showRenamePlaylistDialog = true
                                            playlistMenuName = null
                                        }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                                        DropdownMenuItem(text = { Text("Export / share Sonicly file") }, onClick = {
                                            onSharePlaylist(name)
                                            playlistMenuName = null
                                        }, leadingIcon = { Icon(Icons.Default.Share, null) })
                                        DropdownMenuItem(text = { Text("Delete playlist") }, onClick = {
                                            onDeletePlaylist(name)
                                            playlistMenuName = null
                                        }, leadingIcon = { Icon(Icons.Default.DeleteOutline, null) })
                                    }
                                }
                            }
                        }
                    }
                    if (playlists.isEmpty()) item { EmptyState("No playlists yet", "Create a playlist and add songs from your library.", Icons.Default.QueueMusic) }
                }
            } else {
                if (tab != "Favorites" && tab != "Playlists") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (tab == "Home") "Your library" else if (tab == "Queue") "Up next" else "Browse ${tab.lowercase()}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text(if (tab == "Queue") "${shown.size} tracks in the play queue" else "${shown.size} items on this device", color = Muted, fontSize = 12.sp)
                        }
                        TextButton(onClick = onScan) { Text("SCAN", color = Purple, fontWeight = FontWeight.Bold) }
                    }
                } else if (tab == "Playlists") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onSelectedPlaylist(null) }) { Icon(Icons.Default.ArrowBack, null); Text("All playlists") }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onSharePlaylist(selectedPlaylist ?: "") }) { Icon(Icons.Default.Share, null); Text("Export") }
                        TextButton(onClick = {
                            renamePlaylistOriginal = selectedPlaylist ?: ""
                            renamePlaylistInput = selectedPlaylist ?: ""
                            showRenamePlaylistDialog = true
                        }) { Icon(Icons.Default.Edit, null); Text("Rename") }
                        FilledTonalButton(
                            enabled = !playlistTracks.isNullOrEmpty(),
                            onClick = { val list = playlistTracks ?: emptyList(); list.firstOrNull()?.let { onPlayChosen(list, it) } }
                        ) { Icon(Icons.Default.PlayArrow, null); Text("Play") }
                    }
                }
                if (selectionMode) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(selectedTrackIds.size.toString() + " selected", color = Purple, modifier = Modifier.weight(1f))
                        TextButton(enabled = selectedTrackIds.isNotEmpty() && playlists.isNotEmpty(), onClick = { showSelectedAddDialog = true }) { Text("Add to playlist") }
                        TextButton(onClick = { selectionMode = false; selectedTrackIds = emptySet() }) { Text("Cancel") }
                    }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(shown, key = { it.id }) { track ->
                        TrackRow(track, tab, trackArtworks[track.id], trackArtists[track.id], favorites.contains(track.id), selectionMode, selectedTrackIds.contains(track.id),
                            { if (selectionMode) { selectedTrackIds = if (track.id in selectedTrackIds) selectedTrackIds - track.id else selectedTrackIds + track.id } else onPlayChosen(shown, track) },
                            { if (favorites.contains(track.id)) onUnfavorite(track) else onFavorite(track) },
                            { addDialogTrack = track },
                            { if (!selectionMode) addDialogTrack = track else selectedTrackIds = if (track.id in selectedTrackIds) selectedTrackIds - track.id else selectedTrackIds + track.id })
                    }
                    if (shown.isEmpty()) item {
                        EmptyState(if (tracks.isEmpty()) "Your music will appear here" else "Nothing here yet",
                            if (tracks.isEmpty()) "Allow audio access, then scan your phone to find your songs." else "Add songs or try another search.", Icons.Default.LibraryMusic)
                    }
                }
            }
            if (true) {
                NavigationBar(containerColor = Color(0xFF17131E), contentColor = Purple) {
                    listOf("Home" to Icons.Default.Home, "Playlists" to Icons.Default.QueueMusic, "Favorites" to Icons.Default.Favorite, "Recently" to Icons.Default.History, "Queue" to Icons.Default.PlaylistPlay, "Social" to Icons.Default.People, "Settings" to Icons.Default.Settings).forEach { (name, icon) ->
                        NavigationBarItem(selected = tab == name, onClick = { onTab(name); onSelectedPlaylist(null) }, icon = { Icon(icon, null) }, label = { Text(name) })
                    }
                }
            }
        }
        if (!fullPlayer) {
            Surface(color = Color(0xFF282132), tonalElevation = 7.dp) {
                Row(Modifier.fillMaxWidth().clickable { onOpenPlayer() }.navigationBarsPadding().padding(horizontal = 15.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LocalArtwork(trackArtworks[trackId], Modifier.size(43.dp).clip(RoundedCornerShape(11.dp)), Icons.Default.Album)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(artist, color = Muted, fontSize = 11.sp, maxLines = 1)
                    }
                    IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White) }
                    IconButton(onClick = onToggle) { Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, "Play or pause", tint = Purple, modifier = Modifier.size(32.dp)) }
                    IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
                }
            }
        }
    }
    }
    }
    }
}

@Composable
private fun LocalArtwork(uri: String?, modifier: Modifier, fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector) {
    val context = LocalContext.current
    val artwork = remember(uri) {
        try {
            uri?.let { saved -> context.contentResolver.openInputStream(android.net.Uri.parse(saved))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }
        } catch (_: Exception) { null }
    }
    if (artwork != null) {
        Image(bitmap = artwork, contentDescription = "Artwork", modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF7556A7), Color(0xFF30283D)))), contentAlignment = Alignment.Center) {
            Icon(fallbackIcon, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

private suspend fun translateLyricsText(source: String, targetLanguage: String): String = withContext(Dispatchers.IO) {
    val target = targetLanguage.trim().lowercase().take(8)
    require(target.matches(Regex("[a-z]{2,3}(-[a-z]{2})?"))) { "Enter a language code such as en, el or ur." }
    require(source.isNotBlank()) { "Add lyrics before translating." }
    val encodedText = java.net.URLEncoder.encode(source.take(5000), "UTF-8")
    val encodedTarget = java.net.URLEncoder.encode(target, "UTF-8")
    val connection = (java.net.URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$encodedTarget&dt=t&q=$encodedText").openConnection() as java.net.HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 25000
        setRequestProperty("User-Agent", "Sonicly-Android")
    }
    try {
        val code = connection.responseCode
        val response = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw IllegalStateException("Translation service returned $code.")
        val segments = org.json.JSONArray(response).optJSONArray(0) ?: throw IllegalStateException("Translation response was not readable.")
        buildString {
            for (i in 0 until segments.length()) {
                val segment = segments.optJSONArray(i)
                if (segment != null) append(segment.optString(0))
            }
        }.ifBlank { throw IllegalStateException("No translated text was returned.") }
    } finally { connection.disconnect() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetSongAction(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Purple, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
        Icon(Icons.Default.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackRow(track: MusicTrack, tab: String, artworkUri: String?, artistOverride: String?, favorite: Boolean, selectionMode: Boolean, selected: Boolean, onPlay: () -> Unit, onFavorite: () -> Unit, onAdd: () -> Unit, onLongPress: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Panel).combinedClickable(onClick = onPlay, onLongClick = onLongPress).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        LocalArtwork(artworkUri, Modifier.size(46.dp).clip(RoundedCornerShape(11.dp)), if (tab == "Albums") Icons.Default.Album else if (tab == "Artists") Icons.Default.Person else Icons.Default.MusicNote)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (tab == "Albums") track.album else if (tab == "Artists") track.artist else track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (tab == "Albums") (artistOverride ?: track.artist) else if (tab == "Artists") "Artist" else (artistOverride ?: track.artist), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selectionMode) {
            Checkbox(checked = selected, onCheckedChange = { onLongPress() })
        } else {
            IconButton(onClick = onFavorite) { Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite", tint = if (favorite) Purple else Muted) }
            IconButton(onClick = onAdd) { Icon(Icons.Default.MoreVert, "More options", tint = Muted) }
        }
    }
}

@Composable
private fun VerticalEqFader(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    Canvas(
        modifier.pointerInput(Unit) {
            detectDragGestures { change, _ ->
                change.consume()
                val progress = (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                onValueChange(progress * 2f - 1f)
            }
        }.pointerInput(Unit) {
            detectTapGestures { tap ->
                val progress = (1f - tap.y / size.height.toFloat()).coerceIn(0f, 1f)
                onValueChange(progress * 2f - 1f)
            }
        }
    ) {
        val centerX = size.width / 2f
        val top = 8.dp.toPx()
        val bottom = size.height - 8.dp.toPx()
        val zeroY = top + (bottom - top) * 0.5f
        val valueY = top + (bottom - top) * (1f - ((value.coerceIn(-1f, 1f) + 1f) / 2f))
        drawLine(Color(0xFF51495F), Offset(centerX, top), Offset(centerX, bottom), 5.dp.toPx(), cap = StrokeCap.Round)
        drawLine(Purple.copy(alpha = 0.8f), Offset(centerX, zeroY), Offset(centerX, valueY), 5.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(Color.White, 6.dp.toPx(), Offset(centerX, valueY))
        drawCircle(Purple, 2.4.dp.toPx(), Offset(centerX, valueY))
    }
}

@Composable
private fun FullPlayer(title: String, artist: String, playing: Boolean, onToggle: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit, onClose: () -> Unit, position: Long, duration: Long, onSeek: (Long) -> Unit, shuffleEnabled: Boolean, onShuffle: () -> Unit, onRepeat: () -> Unit, repeatMode: Int, eqAvailable: Boolean, onEqBand: (Int, Int) -> Unit, onBass: (Int) -> Unit, onReverb: (Short) -> Unit, onVirtualizer: (Int) -> Unit, chapters: List<MusicChapter>, onAddChapter: (String, Long) -> Unit, onSeekChapter: (Long) -> Unit, cloudToken: String, trackId: Long, artworkUri: String?) {
    var showEffects by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyricsText by remember { mutableStateOf("") }
    var translatedLyrics by remember { mutableStateOf("") }
    var translationLanguage by remember { mutableStateOf("en") }
    var translationBusy by remember { mutableStateOf(false) }
    var lyricsStatus by remember { mutableStateOf("Lyrics stay on this device until you sync them.") }
    val playerScope = rememberCoroutineScope()
    val lyricsContext = LocalContext.current
    LaunchedEffect(showLyrics, trackId) {
        if (showLyrics && trackId > 0L) {
            translatedLyrics = lyricsContext.getSharedPreferences("sonicly_translations", Context.MODE_PRIVATE)
                .getString("track_$trackId", "") ?: ""
        }
    }
    LaunchedEffect(showLyrics, cloudToken, trackId) {
        if (showLyrics && cloudToken.isNotBlank() && trackId > 0L) {
            lyricsStatus = "Loading synced lyrics…"
            try { lyricsText = SoniclySocial.loadLyrics(cloudToken, trackId.toString()) ?: ""; lyricsStatus = "Lyrics loaded from Sonicly Cloud." }
            catch (e: Exception) { lyricsStatus = e.message ?: "Could not load synced lyrics." }
        }
    }
    if (showLyrics) AlertDialog(onDismissRequest = { showLyrics = false }, title = { Text("Track lyrics") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = lyricsText, onValueChange = { lyricsText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 240.dp), label = { Text("Original lyrics · editable") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = translationLanguage, onValueChange = { translationLanguage = it.take(8) }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Target language code") }, placeholder = { Text("en, el, ur, es…") })
                Spacer(Modifier.width(8.dp))
                Button(enabled = lyricsText.isNotBlank() && !translationBusy, onClick = {
                    playerScope.launch {
                        translationBusy = true
                        lyricsStatus = "Translating lyrics online…"
                        try {
                            translatedLyrics = translateLyricsText(lyricsText, translationLanguage)
                            lyricsContext.getSharedPreferences("sonicly_translations", Context.MODE_PRIVATE).edit()
                                .putString("track_$trackId", translatedLyrics).apply()
                            lyricsStatus = "Translation ready. You can edit it below."
                        } catch (e: Exception) { lyricsStatus = e.message ?: "Translation failed. Check your internet connection and language code." }
                        finally { translationBusy = false }
                    }
                }) { Text(if (translationBusy) "…" else "Translate") }
            }
            OutlinedTextField(value = translatedLyrics, onValueChange = { translatedLyrics = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp), label = { Text("Translated lyrics · fully editable") })
            Row {
                TextButton(onClick = {
                    lyricsContext.getSharedPreferences("sonicly_translations", Context.MODE_PRIVATE).edit()
                        .putString("track_$trackId", translatedLyrics).apply()
                    lyricsStatus = "Your edited translation was saved on this phone."
                }) { Text("Save translation") }
                TextButton(onClick = { translatedLyrics = "" }) { Text("Clear translation") }
            }
            Text(lyricsStatus, color = Purple, fontSize = 12.sp)
            Text("Translation requires internet. Use language codes such as en, el, ur, es, fr or ar. Original lyrics are kept separately.", color = Muted, fontSize = 11.sp)
            if (cloudToken.isBlank()) Text("Sign in to Sonicly Cloud to sync original lyrics between devices.", color = Muted, fontSize = 12.sp)
        } }, confirmButton = { Row {
            TextButton(enabled = cloudToken.isNotBlank() && trackId > 0L, onClick = {
                playerScope.launch {
                    lyricsStatus = "Saving lyrics and track information…"
                    try {
                        lyricsStatus = SoniclySocial.saveLyrics(cloudToken, trackId.toString(), lyricsText)
                        SoniclySocial.saveTrackMetadata(cloudToken, trackId.toString(), title, artist, JSONObject().put("source", "MediaStore").put("track_id", trackId.toString()))
                        lyricsStatus = "Lyrics and track metadata synced."
                    } catch (e: Exception) { lyricsStatus = e.message ?: "Sync failed." }
                }
            }) { Text("Save & sync") }
            TextButton(onClick = { showLyrics = false }) { Text("Done") }
        } })
    var newChapterTitle by remember(trackId) { mutableStateOf("") }
    var newChapterTime by remember(trackId) { mutableStateOf(formatTime(position)) }
    var chapterTimeError by remember { mutableStateOf(false) }
    val playerScrollState = rememberScrollState()
    val audioPrefs = remember { lyricsContext.getSharedPreferences("sonicly_audio", Context.MODE_PRIVATE) }
    val levels = remember(trackId) {
        mutableStateListOf<Float>().apply {
            repeat(5) { band -> add((audioPrefs.getInt("band_" + band, 0) / 1500f).coerceIn(-1f, 1f)) }
        }
    }
    var bassLevel by remember(trackId) { mutableFloatStateOf(audioPrefs.getInt("bass", 0) / 1000f) }
    var stereoWidth by remember(trackId) { mutableFloatStateOf(audioPrefs.getInt("virtualizer", 0) / 1000f) }
    var reverbPreset by remember(trackId) { mutableStateOf(
        when (audioPrefs.getInt("reverb", 0)) { 1 -> "Small room"; 3 -> "Large room"; 5 -> "Hall"; else -> "None" }
    ) }
    var customPresetName by remember { mutableStateOf("My preset") }
    var customPresetAvailable by remember { mutableStateOf(audioPrefs.contains("custom_eq_bands")) }
    if (showEffects) AlertDialog(
        onDismissRequest = { showEffects = false },
        title = {
            Column {
                Text("Audio laboratory", fontWeight = FontWeight.Bold)
                Text("COMPACT 5-BAND EQUALIZER", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!eqAvailable) {
                    Text("Audio effects are unavailable for this playback session on this device.")
                } else {
                    val presets = listOf(
                        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
                        "Bass" to listOf(0.85f, 0.55f, 0.10f, -0.12f, -0.15f),
                        "Vocal" to listOf(-0.25f, 0.05f, 0.55f, 0.45f, 0.15f),
                        "Acoustic" to listOf(0.15f, 0.30f, 0.40f, 0.25f, 0.35f),
                        "Rock" to listOf(0.55f, 0.30f, -0.05f, 0.35f, 0.55f),
                        "Classical" to listOf(0.35f, 0.20f, -0.10f, 0.25f, 0.45f),
                        "Treble" to listOf(-0.45f, -0.20f, 0.10f, 0.55f, 0.85f)
                    )
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        presets.forEach { (name, values) ->
                            FilterChip(selected = false, onClick = {
                                values.forEachIndexed { index, value ->
                                    levels[index] = value
                                    onEqBand(index, (value * 1500).toInt())
                                }
                            }, label = { Text(name, fontSize = 11.sp) })
                        }
                        if (customPresetAvailable) {
                            FilterChip(selected = false, onClick = {
                                val saved = audioPrefs.getString("custom_eq_bands", "")!!.split(",")
                                saved.forEachIndexed { index, raw ->
                                    val value = raw.toFloatOrNull() ?: 0f
                                    if (index < levels.size) { levels[index] = value; onEqBand(index, (value * 1500).toInt()) }
                                }
                                bassLevel = audioPrefs.getFloat("custom_eq_bass", 0f)
                                stereoWidth = audioPrefs.getFloat("custom_eq_width", 0f)
                                reverbPreset = audioPrefs.getString("custom_eq_reverb", "None") ?: "None"
                                onBass((bassLevel * 1000).toInt())
                                onVirtualizer((stereoWidth * 1000).toInt())
                                onReverb(when (reverbPreset) { "Small room" -> 1; "Large room" -> 3; "Hall" -> 5; else -> 0 }.toShort())
                            }, label = { Text(audioPrefs.getString("custom_eq_name", "My preset") ?: "My preset", fontSize = 11.sp) })
                        }
                    }
                    Surface(color = Color(0xFF17131E), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 10.dp)) {
                            Text("FREQUENCY BANDS", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
                            Spacer(Modifier.height(3.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                val frequencies = listOf("60", "230", "910", "3.6k", "14k")
                                val labels = listOf("SUB", "LOW", "MID", "HIGH", "AIR")
                                levels.forEachIndexed { index, value ->
                                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(labels[index], color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                        Text(if (value >= 0f) "+" + (value * 12f).toInt().toString() else (value * 12f).toInt().toString(), color = Purple, fontSize = 10.sp)
                                        VerticalEqFader(value, { v ->
                                            levels[index] = v
                                            onEqBand(index, (v * 1500).toInt())
                                        }, Modifier.width(27.dp).height(88.dp))
                                        Text(frequencies[index] + " Hz", color = Muted, fontSize = 8.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Bass boost", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text((bassLevel * 100).toInt().toString() + "%", color = Purple, fontSize = 11.sp)
                        }
                        Slider(value = bassLevel, onValueChange = { bassLevel = it; onBass((it * 1000).toInt()) }, valueRange = 0f..1f)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Stereo widen", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text((stereoWidth * 100).toInt().toString() + "%", color = Purple, fontSize = 11.sp)
                        }
                        Slider(value = stereoWidth, onValueChange = { stereoWidth = it; onVirtualizer((it * 1000).toInt()) }, valueRange = 0f..1f)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Reverb", color = Color.White, fontSize = 12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("None" to 0, "Small room" to 1, "Large room" to 3, "Hall" to 5).forEach { (name, preset) ->
                                FilterChip(selected = reverbPreset == name, onClick = { reverbPreset = name; onReverb(preset.toShort()) }, label = { Text(name, fontSize = 10.sp) })
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = customPresetName, onValueChange = { customPresetName = it.take(24) },
                            modifier = Modifier.weight(1f), singleLine = true, label = { Text("Preset name") })
                        TextButton(onClick = {
                            audioPrefs.edit()
                                .putString("custom_eq_name", customPresetName.trim().ifBlank { "My preset" })
                                .putString("custom_eq_bands", levels.joinToString(","))
                                .putFloat("custom_eq_bass", bassLevel)
                                .putFloat("custom_eq_width", stereoWidth)
                                .putString("custom_eq_reverb", reverbPreset)
                                .apply()
                            customPresetAvailable = true
                        }) { Text("Save") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            levels.indices.forEach { index -> levels[index] = 0f; onEqBand(index, 0) }
                            bassLevel = 0f; onBass(0)
                            stereoWidth = 0f; onVirtualizer(0)
                            reverbPreset = "None"; onReverb(0)
                        }) { Text("Reset") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showEffects = false }) { Text("Done") } }
    )

    val discAnimation = rememberInfiniteTransition()
    val discRotation by discAnimation.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(14000, easing = LinearEasing), repeatMode = RepeatMode.Restart)
    )
    val pulseAnimation by discAnimation.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(animation = tween(430, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse)
    )
    val livePulse = if (playing) pulseAnimation else 0.96f
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF30223F), Color(0xFF15131A), Ink)))
            .verticalScroll(playerScrollState).padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close player", tint = Color.White, modifier = Modifier.size(32.dp)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PLAYING FROM YOUR LIBRARY", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                Text("Now playing", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = { showEffects = true }) { Icon(Icons.Default.GraphicEq, "Audio laboratory", tint = Purple) }
        }
        Box(Modifier.fillMaxWidth().height(212.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(206.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val radius = size.minDimension / 2f
                    drawCircle(
                        color = Purple.copy(alpha = (0.34f * (livePulse - 0.75f) / 0.29f).coerceIn(0.12f, 0.42f)),
                        radius = radius * livePulse,
                        style = Stroke(width = 5.dp.toPx())
                    )
                    drawCircle(color = Purple.copy(alpha = 0.18f), radius = radius * 0.91f, style = Stroke(width = 1.5.dp.toPx()))
                    drawCircle(color = Color.White.copy(alpha = 0.06f), radius = radius * 0.84f, style = Stroke(width = 1.dp.toPx()))
                }
                Box(
                    Modifier.size(182.dp).rotate(discRotation).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFF48434D), Color(0xFF17151B), Color(0xFF08080B)))),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        for (groove in 1..11) {
                            drawCircle(
                                color = Color.White.copy(alpha = if (groove % 2 == 0) 0.12f else 0.07f),
                                radius = size.minDimension * (0.22f + groove * 0.031f),
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                        drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = size.minDimension * 0.20f)
                    }
                    LocalArtwork(artworkUri, Modifier.size(76.dp).clip(CircleShape), Icons.Default.GraphicEq)
                }
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFFDDD9E3)))
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, color = Muted, fontSize = 14.sp, maxLines = 1)
        }
        Spacer(Modifier.height(9.dp))
        Slider(
            value = if (duration > 0) position.coerceIn(0L, duration).toFloat() else 0f,
            onValueChange = { if (duration > 0) onSeek(it.toLong()) },
            valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
            enabled = duration > 0
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(position), color = Muted, fontSize = 11.sp)
            Text(formatTime(duration), color = Muted, fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { playerScope.launch { playerScrollState.animateScrollTo(playerScrollState.maxValue) } }) { Icon(Icons.Default.Bookmarks, null); Spacer(Modifier.width(4.dp)); Text("Chapters") }
            TextButton(onClick = { showLyrics = true }) { Icon(Icons.Default.MusicNote, null); Spacer(Modifier.width(4.dp)); Text("Lyrics") }
            IconButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, "Shuffle", tint = if (shuffleEnabled) Purple else Muted) }
            IconButton(onClick = onRepeat) { Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", tint = if (repeatMode == Player.REPEAT_MODE_OFF) Muted else Purple) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSeek((position - 10000L).coerceAtLeast(0L)) }) { Icon(Icons.Default.Replay10, "Back 10 seconds", tint = Color.White) }
            IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(35.dp)) }
            FilledIconButton(onClick = onToggle, modifier = Modifier.size(64.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Purple, contentColor = Ink)) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(35.dp)) }
            IconButton(onClick = { onSeek((position + 10000L).coerceAtMost(duration)) }) { Icon(Icons.Default.Forward10, "Forward 10 seconds", tint = Color.White) }
        }
        Text("Vinyl spins during playback · outer ring responds to playback", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Chapters", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Add markers anywhere in this song. Tap a marker to jump there.", color = Muted, fontSize = 11.sp)
                    }
                    Text(chapters.size.toString(), color = Purple, fontWeight = FontWeight.Bold)
                }
                OutlinedTextField(value = newChapterTitle, onValueChange = { newChapterTitle = it.take(80) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Chapter name") },
                    placeholder = { Text("Intro, chorus, solo…") })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newChapterTime,
                        onValueChange = { newChapterTime = it.filter { ch -> ch.isDigit() || ch == ':' }.take(8); chapterTimeError = false },
                        modifier = Modifier.weight(1f), singleLine = true, label = { Text("Start time") },
                        placeholder = { Text("0:30") }
                    )
                    Button(
                        enabled = newChapterTitle.isNotBlank() && parseTimeToMs(newChapterTime) != null &&
                            (duration <= 0L || (parseTimeToMs(newChapterTime) ?: Long.MAX_VALUE) <= duration),
                        onClick = {
                            val markerTime = parseTimeToMs(newChapterTime)
                            if (markerTime != null) {
                                onAddChapter(newChapterTitle, markerTime)
                                newChapterTitle = ""
                                chapterTimeError = false
                            } else chapterTimeError = true
                        }
                    ) { Icon(Icons.Default.Add, null); Text("Add") }
                }
                if (chapterTimeError || (newChapterTime.isNotBlank() && parseTimeToMs(newChapterTime) == null)) {
                    Text("Use minutes:seconds, for example 0:30 or 2:15.", color = Color(0xFFFFB4AB), fontSize = 11.sp)
                }
                if (duration > 0L && parseTimeToMs(newChapterTime)?.let { it > duration } == true) {
                    Text("That timestamp is past the end of this song.", color = Color(0xFFFFB4AB), fontSize = 11.sp)
                }
                if (chapters.isEmpty()) {
                    Text("No chapters yet. Add your first marker above.", color = Muted, fontSize = 12.sp)
                } else {
                    chapters.forEachIndexed { index, chapter ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF211C2A)).clickable { onSeekChapter(chapter.positionMs) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text((index + 1).toString(), color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(10.dp))
                            Text(chapter.title, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatTime(chapter.positionMs), color = Muted, fontSize = 11.sp)
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.Default.PlayArrow, null, tint = Purple, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
    }
}

private fun parseTimeToMs(raw: String): Long? {
    val parts = raw.trim().split(":")
    if (parts.size !in 2..3 || parts.any { it.isBlank() }) return null
    val values = parts.map { it.toLongOrNull() ?: return null }
    if (values.any { it < 0L }) return null
    if (values.size == 2 && values[1] >= 60L) return null
    if (values.size == 3 && (values[1] >= 60L || values[2] >= 60L)) return null
    val seconds = if (values.size == 2) values[0] * 60L + values[1]
        else values[0] * 3600L + values[1] * 60L + values[2]
    return seconds.takeIf { it <= Long.MAX_VALUE / 1000L }?.times(1000L)
}

private fun formatTime(milliseconds: Long): String {
    val total = (milliseconds / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60L, total % 60L)
}

@Composable
private fun EmptyState(title: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(Modifier.fillMaxWidth().padding(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Purple, modifier = Modifier.size(52.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Text(description, color = Muted, fontSize = 13.sp)
    }
}
