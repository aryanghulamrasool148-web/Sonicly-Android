package com.sonicly.three

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.media.MediaPlayer
import android.widget.VideoView
import android.net.Uri
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

private suspend fun loadSocialImage(url: String): Bitmap? = withContext(Dispatchers.IO) { try { URL(url).openStream().use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null } }

private val SocialInk = Color(0xFF0D0B13)
private val SocialPanel = Color(0xFF1B1723)
private val SocialPurple = Color(0xFFB99BFF)
private val SocialMuted = Color(0xFFAAA2B5)

@Composable
internal fun SoniclySocialCenter(token: String, email: String, onBack: () -> Unit, onOpenCloud: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var displayName by remember { mutableStateOf("") }
    var myUserId by remember { mutableStateOf("") }
    var groupMemberId by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var redeemCode by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(JSONArray()) }
    var friends by remember { mutableStateOf(JSONArray()) }
    var groups by remember { mutableStateOf(JSONArray()) }
    var sharedPlaylists by remember { mutableStateOf(JSONArray()) }
    var playlistInviteCode by remember { mutableStateOf("") }
    var activeFriend by remember { mutableStateOf<JSONObject?>(null) }
    var activeGroup by remember { mutableStateOf<JSONObject?>(null) }
    var messages by remember { mutableStateOf(JSONArray()) }
    var groupMessages by remember { mutableStateOf(JSONArray()) }
    var draft by remember { mutableStateOf("") }
    var groupDraft by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Private messages are limited to accepted friends. You can block accounts.") }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var mediaLinks by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var mediaBitmaps by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var voicePlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var activeVoiceId by remember { mutableStateOf<String?>(null) }
    var voiceIsPlaying by remember { mutableStateOf(false) }
    var avatarBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var wallpaperBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showStickerTray by remember { mutableStateOf(false) }

    fun runTask(task: suspend () -> Unit) {
        if (token.isBlank()) { status = "Sign in through Sonicly Cloud before using Social."; return }
        scope.launch {
            busy = true
            try { task() } catch (e: Exception) { status = e.message ?: "Social request failed." }
            finally { busy = false }
        }
    }
    fun playVoiceMessage(url: String, messageId: String) {
        if (activeVoiceId == messageId && voicePlayer != null) {
            if (voicePlayer?.isPlaying == true) {
                voicePlayer?.pause()
                voiceIsPlaying = false
            } else {
                try { voicePlayer?.start(); voiceIsPlaying = true } catch (_: Exception) { status = "Unable to resume voice message." }
            }
            return
        }
        try {
            voicePlayer?.release()
            voicePlayer = null
            activeVoiceId = messageId
            voiceIsPlaying = false
            val player = MediaPlayer()
            voicePlayer = player
            player.setDataSource(url)
            player.setOnPreparedListener {
                it.start()
                voiceIsPlaying = true
                status = "Playing voice message."
            }
            player.setOnCompletionListener {
                voiceIsPlaying = false
                activeVoiceId = null
                voicePlayer?.release()
                voicePlayer = null
            }
            player.setOnErrorListener { _, _, _ ->
                voiceIsPlaying = false
                status = "Could not play this voice message. Try opening it externally."
                voicePlayer?.release()
                voicePlayer = null
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            voicePlayer?.release()
            voicePlayer = null
            activeVoiceId = null
            status = e.message ?: "Unable to play voice message."
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            try { recorder?.stop() } catch (_: Exception) { }
            try { recorder?.release() } catch (_: Exception) { }
            recorder = null
            try { voicePlayer?.release() } catch (_: Exception) { }
            voicePlayer = null
        }
    }
    fun beginVoiceRecording() {
        try {
            val file = File(context.cacheDir, "sonicly-voice-${System.currentTimeMillis()}.m4a")
            val active = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setMaxDuration(120000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = active
            voiceFile = file
            isRecording = true
            status = "Recording voice message. Tap the microphone again to send."
        } catch (e: Exception) {
            recorder?.release()
            recorder = null
            isRecording = false
            status = e.message ?: "Unable to start voice recording."
        }
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) beginVoiceRecording() else status = "Microphone permission is needed for voice messages."
    }
    fun finishVoiceRecording() {
        val file = voiceFile
        try { recorder?.stop() } catch (_: Exception) { }
        try { recorder?.release() } catch (_: Exception) { }
        recorder = null
        voiceFile = null
        isRecording = false
        if (file != null && file.exists() && file.length() > 0L) runTask {
            val path = SoniclySocial.uploadChatMedia(token, context.contentResolver, Uri.fromFile(file), "audio/mp4")
            if (activeGroup != null) {
                val id = activeGroup!!.optString("id")
                status = SoniclySocial.sendGroupMediaMessage(token, id, path, "voice")
                groupMessages = SoniclySocial.groupConversation(token, id)
            } else if (activeFriend != null) {
                val id = activeFriend!!.optString("user_id")
                status = SoniclySocial.sendMediaMessage(token, id, path, "voice")
                messages = SoniclySocial.conversation(token, id)
            }
            file.delete()
        } else status = "Voice recording was empty."
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) runTask {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            if (!mime.startsWith("image/")) throw IllegalArgumentException("Choose an image for your profile photo.")
            val path = SoniclySocial.uploadAvatar(token, context.contentResolver, uri, mime)
            avatarBitmap = loadSocialImage(SoniclySocial.signedMediaUrl(token, "sonicly-avatars", path))
            status = "Profile photo updated."
        }
    }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) runTask {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            if (!mime.startsWith("image/")) throw IllegalArgumentException("Choose an image for the chat background.")
            val path = SoniclySocial.saveChatWallpaper(token, context.contentResolver, uri, mime)
            wallpaperBitmap = loadSocialImage(SoniclySocial.signedMediaUrl(token, "sonicly-wallpapers", path))
            status = "Chat background updated."
        }
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) runTask {
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val path = SoniclySocial.uploadChatMedia(token, context.contentResolver, uri, mime)
            val kind = when {
                mime.startsWith("image/") -> "image"
                mime.startsWith("video/") -> "video"
                mime.startsWith("audio/") -> "audio"
                else -> "file"
            }
            if (activeGroup != null) {
                val id = activeGroup!!.optString("id")
                status = SoniclySocial.sendGroupMediaMessage(token, id, path, kind)
                groupMessages = SoniclySocial.groupConversation(token, id)
            } else if (activeFriend != null) {
                val id = activeFriend!!.optString("user_id")
                status = SoniclySocial.sendMediaMessage(token, id, path, kind)
                messages = SoniclySocial.conversation(token, id)
            }
        }
    }

    LaunchedEffect(token) {
        if (token.isNotBlank()) {
            runTask {
                myUserId = SoniclySocial.userId(token)
                val profile = SoniclySocial.profile(token)
                displayName = profile.optString("display_name", "")
                username = profile.optString("username", "")
                val avatarPath = profile.optString("avatar_path")
                if (avatarPath.isNotBlank()) avatarBitmap = loadSocialImage(SoniclySocial.signedMediaUrl(token, "sonicly-avatars", avatarPath))
                val wallpaperPath = SoniclySocial.chatWallpaper(token)
                if (!wallpaperPath.isNullOrBlank()) wallpaperBitmap = loadSocialImage(SoniclySocial.signedMediaUrl(token, "sonicly-wallpapers", wallpaperPath))
                friends = SoniclySocial.friends(token)
                groups = SoniclySocial.groups(token)
                sharedPlaylists = SoniclySocial.cloudPlaylists(token)
                status = "Signed in as $email"
            }
        }
    }


    LaunchedEffect(token, activeFriend?.optString("user_id"), activeGroup?.optString("id")) {
        if (token.isNotBlank() && (activeFriend != null || activeGroup != null)) {
            while (true) {
                delay(3500)
                try {
                    if (activeGroup != null) {
                        groupMessages = SoniclySocial.groupConversation(token, activeGroup!!.optString("id"))
                    } else if (activeFriend != null) {
                        messages = SoniclySocial.conversation(token, activeFriend!!.optString("user_id"))
                    }
                } catch (_: Exception) {
                    // Keep the current conversation visible during temporary network loss.
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(SocialInk).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = SocialPurple) }; Text("Sonicly Social", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                Text("Friends, messages and shared listening", color = SocialMuted, fontSize = 12.sp)
            }
            IconButton(onClick = onOpenCloud) { Icon(Icons.Default.Cloud, "Sonicly Cloud", tint = SocialPurple) }; if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = SocialPurple, strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(8.dp))
        Text(status, color = SocialPurple, fontSize = 12.sp)
        if (token.isBlank()) {
            Spacer(Modifier.height(18.dp))
            Text("Sign in to Sonicly Cloud from the cloud icon to unlock your profile, friends and chats.", color = Color.White)
        } else {
            if (activeFriend != null || activeGroup != null) {
                val isGroup = activeGroup != null
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { activeFriend = null; activeGroup = null }) { Icon(Icons.Default.ArrowBack, null, tint = SocialPurple) }
                    Text(if (isGroup) activeGroup?.optString("name") ?: "Group" else activeFriend?.optString("display_name") ?: "Friend",
                        color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    IconButton(enabled = !busy, onClick = { wallpaperPicker.launch("image/*") }) { Icon(Icons.Default.Wallpaper, "Change chat background", tint = SocialPurple) }
                    if (!isGroup) TextButton(onClick = {
                        val id = activeFriend?.optString("user_id").orEmpty()
                        runTask { status = SoniclySocial.blockFriend(token, id); activeFriend = null; friends = SoniclySocial.friends(token) }
                    }) { Text("Block", color = Color(0xFFFF8B8B)) }
                }
                val rows = if (isGroup) groupMessages else messages
                LaunchedEffect(token, activeFriend?.optString("user_id"), activeGroup?.optString("id"), rows.length()) {
                    val loaded = mutableMapOf<String, String>()
                    for (index in 0 until rows.length()) {
                        val item = rows.optJSONObject(index) ?: continue
                        val path = item.optString("media_path")
                        if (path.isNotBlank()) {
                            try { loaded[item.optString("id")] = SoniclySocial.signedMediaUrl(token, "sonicly-chat-media", path) } catch (_: Exception) { }
                        }
                    }
                    mediaLinks = loaded
                    val previews = mutableMapOf<String, Bitmap>()
                    for ((messageId, url) in loaded) {
                        val row = (0 until rows.length()).asSequence().mapNotNull { rows.optJSONObject(it) }
                            .firstOrNull { it.optString("id") == messageId }
                        if (row?.optString("media_type") == "image") {
                            loadSocialImage(url)?.let { previews[messageId] = it }
                        }
                    }
                    mediaBitmaps = previews
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    wallpaperBitmap?.let { Image(it.asImageBitmap(), null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.22f) }
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items((0 until rows.length()).mapNotNull { rows.optJSONObject(it) }) { row ->
                        val mine = row.optString("from_user_id") == myUserId
                        Column(Modifier.fillMaxWidth().background(if (mine) Color(0xFF35264A) else SocialPanel, RoundedCornerShape(12.dp)).padding(10.dp)) {
                            val body = row.optString("body")
                            val mediaPath = row.optString("media_path")
                            if (body.isNotBlank()) Text(body, color = Color.White, fontSize = 14.sp)
                            if (mediaPath.isNotBlank()) {
                                val kind = row.optString("media_type", "file")
                                Text(when (kind) { "image" -> "Photo / GIF attachment"; "video" -> "Video attachment"; "voice" -> "Voice message"; "audio" -> "Audio attachment"; else -> "File attachment" }, color = Color.White, fontSize = 13.sp)
                                val messageId = row.optString("id")
                                mediaBitmaps[messageId]?.let { preview ->
                                    Image(preview.asImageBitmap(), contentDescription = "Shared photo or GIF",
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Fit)
                                }
                                val link = mediaLinks[messageId]
                                if (kind == "voice" && link != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { playVoiceMessage(link, messageId) }) {
                                            Icon(
                                                if (activeVoiceId == messageId && voiceIsPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                                if (activeVoiceId == messageId && voiceIsPlaying) "Pause voice message" else "Play voice message",
                                                tint = SocialPurple
                                            )
                                        }
                                        Text(if (activeVoiceId == messageId && voiceIsPlaying) "Playing voice message" else "Voice message · Tap to play",
                                            color = Color.White, fontSize = 12.sp)
                                    }
                                }
                                if (kind == "video" && link != null) {
                                    AndroidView(
                                        factory = { viewContext ->
                                            VideoView(viewContext).apply {
                                                setVideoURI(Uri.parse(link))
                                                setMediaController(android.widget.MediaController(viewContext))
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().height(220.dp)
                                    )
                                }
                                if (link != null) TextButton(onClick = {
                                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                                    catch (_: Exception) { status = "No app is available to open this attachment." }
                                }) { Text("Open attachment", color = SocialPurple) }
                            }
                            Text(row.optString("created_at"), color = SocialMuted, fontSize = 10.sp)
                        }
                    }
                }
                    }
                if (showStickerTray) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        listOf("❤️", "😂", "🔥", "🎵", "👏", "✨", "😍", "🎧").forEach { sticker ->
                            TextButton(enabled = !busy, onClick = {
                                runTask {
                                    if (isGroup) {
                                        SoniclySocial.sendGroupMessage(token, activeGroup!!.optString("id"), sticker)
                                        groupMessages = SoniclySocial.groupConversation(token, activeGroup!!.optString("id"))
                                    } else {
                                        SoniclySocial.sendMessage(token, activeFriend!!.optString("user_id"), sticker)
                                        messages = SoniclySocial.conversation(token, activeFriend!!.optString("user_id"))
                                    }
                                    showStickerTray = false
                                }
                            }) { Text(sticker, fontSize = 22.sp) }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = !busy, onClick = { showStickerTray = !showStickerTray }) { Icon(Icons.Default.EmojiEmotions, "Open stickers", tint = SocialPurple) }
                    IconButton(enabled = !busy, onClick = { attachmentPicker.launch("*/*") }) { Icon(Icons.Default.AttachFile, "Attach image, video, audio or file", tint = SocialPurple) }
                    IconButton(enabled = !busy, onClick = {
                        if (isRecording) finishVoiceRecording()
                        else if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) beginVoiceRecording()
                        else microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }) { Icon(if (isRecording) Icons.Default.StopCircle else Icons.Default.Mic, if (isRecording) "Stop and send voice message" else "Record voice message", tint = if (isRecording) Color(0xFFFF8B8B) else SocialPurple) }
                    OutlinedTextField(value = if (isGroup) groupDraft else draft,
                        onValueChange = { if (isGroup) groupDraft = it else draft = it },
                        modifier = Modifier.weight(1f), placeholder = { Text("Write a message…") }, singleLine = true)
                    IconButton(enabled = !busy, onClick = {
                        val text = if (isGroup) groupDraft.trim() else draft.trim()
                        if (text.isNotBlank()) runTask {
                            if (isGroup) {
                                SoniclySocial.sendGroupMessage(token, activeGroup!!.optString("id"), text)
                                groupDraft = ""
                                groupMessages = SoniclySocial.groupConversation(token, activeGroup!!.optString("id"))
                            } else {
                                SoniclySocial.sendMessage(token, activeFriend!!.optString("user_id"), text)
                                draft = ""
                                messages = SoniclySocial.conversation(token, activeFriend!!.optString("user_id"))
                            }
                        }
                    }) { Icon(Icons.Default.Send, "Send", tint = SocialPurple) }
                }
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        SocialCard("Your profile") {
                            avatarBitmap?.let { Image(it.asImageBitmap(), null, modifier = Modifier.size(76.dp).clip(CircleShape), contentScale = ContentScale.Crop) }
                            OutlinedTextField(displayName, { displayName = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(username, { username = it }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedButton(enabled = !busy, onClick = { avatarPicker.launch("image/*") }) { Icon(Icons.Default.AddAPhoto, null); Spacer(Modifier.width(6.dp)); Text("Upload profile photo") }
                            Button(enabled = !busy && displayName.isNotBlank(), onClick = { runTask { status = SoniclySocial.updateProfile(token, displayName, username) } }) { Text("Save profile") }
                        }
                    }
                    item {
                        SocialCard("Friend invitations") {
                            Button(enabled = !busy, onClick = { runTask { inviteCode = SoniclySocial.createFriendInvite(token, displayName.ifBlank { "Sonicly listener" }); status = "Invite code created. Share it only with people you know." } }) { Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(6.dp)); Text("Create invite code") }
                            if (inviteCode.isNotBlank()) Text("Your code: $inviteCode", color = SocialPurple, fontWeight = FontWeight.Bold)
                            OutlinedTextField(redeemCode, { redeemCode = it }, label = { Text("Enter friend's invite code") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedButton(enabled = !busy && redeemCode.isNotBlank(), onClick = { runTask { status = SoniclySocial.redeemFriendInvite(token, redeemCode); redeemCode = ""; friends = SoniclySocial.friends(token) } }) { Text("Accept invite") }
                        }
                    }
                    item {
                        SocialCard("Shared playlists") {
                            OutlinedTextField(playlistInviteCode, { playlistInviteCode = it }, label = { Text("Playlist invite code") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(enabled = !busy && playlistInviteCode.isNotBlank(), onClick = { runTask {
                                status = SoniclySocial.redeemPlaylistInvite(token, playlistInviteCode)
                                playlistInviteCode = ""
                                sharedPlaylists = SoniclySocial.cloudPlaylists(token)
                            } }) { Text("Join shared playlist") }
                            for (i in 0 until sharedPlaylists.length()) {
                                val playlist = sharedPlaylists.optJSONObject(i) ?: continue
                                Text(playlist.optString("name") + if (playlist.optBoolean("is_shared")) "  ·  Shared" else "", color = Color.White, modifier = Modifier.padding(vertical = 4.dp))
                            }
                            if (sharedPlaylists.length() == 0) Text("No cloud playlists yet. Share one from your Playlists tab.", color = SocialMuted)
                        }
                    }
                    item {
                        SocialCard("Find people") {
                            OutlinedTextField(searchText, { searchText = it }, label = { Text("Search username or display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(enabled = !busy && searchText.isNotBlank(), onClick = { runTask { searchResults = SoniclySocial.searchProfiles(token, searchText); status = "Search complete. Ask people to share their invite code." } }) { Text("Search") }
                            for (i in 0 until searchResults.length()) {
                                val person = searchResults.optJSONObject(i) ?: continue
                                Text("@${person.optString("username")}  ·  ${person.optString("display_name")}", color = Color.White, modifier = Modifier.padding(vertical = 4.dp))
                            }
                        }
                    }
                    item {
                        SocialCard("Friends") {
                            Text("${friends.length()} accepted friend connections", color = SocialMuted, fontSize = 12.sp)
                            for (i in 0 until friends.length()) {
                                val friend = friends.optJSONObject(i) ?: continue
                                val friendId = friend.optString("friend_id")
                                Row(Modifier.fillMaxWidth().clickable {
                                    activeFriend = JSONObject().put("user_id", friendId).put("display_name", friend.optString("friend_name", "Friend"))
                                    runTask { messages = SoniclySocial.conversation(token, friendId) }
                                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.AccountCircle, null, tint = SocialPurple)
                                    Spacer(Modifier.width(8.dp))
                                    Text(friend.optString("friend_name", "Friend"), color = Color.White, modifier = Modifier.weight(1f))
                                    TextButton(onClick = {
                                        activeFriend = JSONObject().put("user_id", friendId).put("display_name", friend.optString("friend_name", "Friend"))
                                        runTask { messages = SoniclySocial.conversation(token, friendId) }
                                    }) { Text("Message") }
                                }
                            }
                            if (friends.length() == 0) Text("No friends yet. Share an invite code with someone you know.", color = SocialMuted)
                        }
                    }
                    item {
                        SocialCard("Group chats") {
                            OutlinedTextField(groupName, { groupName = it }, label = { Text("New group name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(enabled = !busy && groupName.isNotBlank(), onClick = { runTask { SoniclySocial.createGroup(token, groupName); groupName = ""; groups = SoniclySocial.groups(token); status = "Group created. Add friends by their account ID." } }) { Text("Create group") }
                            OutlinedTextField(groupMemberId, { groupMemberId = it }, label = { Text("Friend account ID (UUID)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            for (i in 0 until groups.length()) {
                                val group = groups.optJSONObject(i) ?: continue
                                TextButton(onClick = {
                                    activeGroup = group
                                    runTask { groupMessages = SoniclySocial.groupConversation(token, group.optString("id")) }
                                }) { Icon(Icons.Default.Groups, null); Text(group.optString("name")) }
                                TextButton(enabled = groupMemberId.isNotBlank() && !busy, onClick = { runTask { status = SoniclySocial.addGroupMember(token, group.optString("id"), groupMemberId.trim()); groupMemberId = "" } }) { Text("Add entered account to this group", color = SocialPurple, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(SocialPanel, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = SocialPurple, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        content()
    }
}
