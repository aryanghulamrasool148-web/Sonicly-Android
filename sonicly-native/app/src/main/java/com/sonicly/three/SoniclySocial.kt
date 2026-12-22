package com.sonicly.three

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal object SoniclySocial {
    private const val BASE = "https://rbaapbxwsejffmomiqgl.supabase.co"
    private const val KEY = "sb_publishable_xAfwG92-iPeYEUONl4Zskw_xnaDo5Zv"

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun request(path: String, method: String, token: String, body: JSONObject? = null, prefer: String? = null): String {
        val c = (URL("$BASE$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("apikey", KEY)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            if (prefer != null) setRequestProperty("Prefer", prefer)
            if (body != null) { doOutput = true; outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) } }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (code !in 200..299) {
            val msg = try { JSONObject(response).optString("message", JSONObject(response).optString("details", response)) } catch (_: Exception) { response }
            throw IllegalStateException(if (msg.isBlank()) "Sonicly Social request failed ($code)" else msg)
        }
        return response
    }

    suspend fun userId(token: String): String = withContext(Dispatchers.IO) {
        JSONObject(request("/auth/v1/user", "GET", token)).getString("id")
    }

    suspend fun saveProfile(token: String, displayName: String, username: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val body = JSONObject().put("user_id", id).put("display_name", displayName.trim().take(40))
            .put("username", username.trim().removePrefix("@").take(24))
        request("/rest/v1/sonicly_profiles?on_conflict=user_id", "POST", token, body, "resolution=merge-duplicates,return=minimal")
        "Profile saved."
    }

    suspend fun createFriendInvite(token: String, inviterName: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val code = UUID.randomUUID().toString().replace("-", "").take(12).uppercase()
        val expiry = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }.time
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val body = JSONObject().put("code", code).put("inviter_id", id)
            .put("expires_at", formatter.format(expiry)).put("inviter_name", inviterName.take(40))
        request("/rest/v1/sonicly_friend_invites", "POST", token, body, "return=minimal")
        code
    }

    suspend fun redeemFriendInvite(token: String, code: String): String = withContext(Dispatchers.IO) {
        val result = request("/rest/v1/rpc/sonicly_redeem_friend_invite", "POST", token, JSONObject().put("p_code", code.trim()))
        "Friend invitation accepted."
    }

    suspend fun friends(token: String): JSONArray = withContext(Dispatchers.IO) {
        val id = userId(token)
        JSONArray(request("/rest/v1/sonicly_friendships?select=user_id,friend_id,status,friend_name,friend_email,blocked&status=eq.accepted&user_id=eq." + id, "GET", token))
    }

    suspend fun sendMessage(token: String, recipientId: String, body: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("from_user_id", id).put("to_user_id", recipientId).put("body", body.trim().take(2000)).put("media_type", "text")
        request("/rest/v1/sonicly_messages", "POST", token, row, "return=minimal")
        "Message sent."
    }

    suspend fun conversation(token: String, otherUserId: String): JSONArray = withContext(Dispatchers.IO) {
        val id = userId(token)
        val filter = "or=(and(from_user_id.eq.$id,to_user_id.eq.$otherUserId),and(from_user_id.eq.$otherUserId,to_user_id.eq.$id))"
        JSONArray(request("/rest/v1/sonicly_messages?select=id,from_user_id,to_user_id,body,media_path,media_type,created_at&$filter&order=created_at.asc&limit=200", "GET", token))
    }

    suspend fun profile(token: String): JSONObject = withContext(Dispatchers.IO) {
        val id = userId(token)
        val rows = JSONArray(request("/rest/v1/sonicly_profiles?select=user_id,display_name,username,avatar_path&user_id=eq." + id + "&limit=1", "GET", token))
        if (rows.length() > 0) rows.getJSONObject(0) else JSONObject().put("user_id", id).put("display_name", "Sonicly listener")
    }

    suspend fun updateProfile(token: String, displayName: String, username: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("user_id", id).put("display_name", displayName.trim().take(40))
            .put("username", username.trim().removePrefix("@").take(24))
        request("/rest/v1/sonicly_profiles?on_conflict=user_id", "POST", token, row, "resolution=merge-duplicates,return=minimal")
        "Profile saved."
    }

    suspend fun searchProfiles(token: String, query: String): JSONArray = withContext(Dispatchers.IO) {
        val q = enc(query.trim())
        JSONArray(request("/rest/v1/sonicly_profiles?select=user_id,display_name,username,avatar_path&or=(username.ilike.%25" + q + "%25,display_name.ilike.%25" + q + "%25)&limit=30", "GET", token))
    }

    suspend fun createGroup(token: String, name: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("owner_id", id).put("name", name.trim().take(50))
        val response = request("/rest/v1/sonicly_groups", "POST", token, row, "return=representation")
        val groupId = JSONArray(response).getJSONObject(0).getString("id")
        request("/rest/v1/sonicly_group_members", "POST", token,
            JSONObject().put("group_id", groupId).put("user_id", id).put("role", "admin"), "return=minimal")
        groupId
    }

    suspend fun groups(token: String): JSONArray = withContext(Dispatchers.IO) {
        val id = userId(token)
        val memberships = JSONArray(request("/rest/v1/sonicly_group_members?select=group_id&user_id=eq.$id", "GET", token))
        val memberIds = (0 until memberships.length()).mapNotNull { memberships.optJSONObject(it)?.optString("group_id")?.takeIf { value -> value.isNotBlank() } }
        val ownedRows = JSONArray(request("/rest/v1/sonicly_groups?select=id&owner_id=eq.$id", "GET", token))
        val ownedIds = (0 until ownedRows.length()).mapNotNull { ownedRows.optJSONObject(it)?.optString("id") }
        val ids = (memberIds + ownedIds).distinct()
        if (ids.isEmpty()) JSONArray() else JSONArray(request("/rest/v1/sonicly_groups?select=id,name,owner_id,created_at&id=in.(" + ids.joinToString(",") + ")&order=created_at.desc", "GET", token))
    }

    suspend fun sendGroupMessage(token: String, groupId: String, body: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("group_id", groupId).put("from_user_id", id).put("body", body.trim().take(2000)).put("media_type", "text")
        request("/rest/v1/sonicly_group_messages", "POST", token, row, "return=minimal")
        "Group message sent."
    }

    suspend fun groupConversation(token: String, groupId: String): JSONArray = withContext(Dispatchers.IO) {
        JSONArray(request("/rest/v1/sonicly_group_messages?select=id,group_id,from_user_id,body,media_path,media_type,created_at&group_id=eq." + groupId + "&order=created_at.asc&limit=200", "GET", token))
    }

    suspend fun addGroupMember(token: String, groupId: String, memberId: String): String = withContext(Dispatchers.IO) {
        request("/rest/v1/sonicly_group_members", "POST", token,
            JSONObject().put("group_id", groupId).put("user_id", memberId).put("role", "member"), "return=minimal")
        "Friend added to group."
    }


    suspend fun saveLyrics(token: String, trackId: String, lyrics: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("owner_id", id).put("track_id", trackId).put("lyrics_text", lyrics.take(30000))
        request("/rest/v1/sonicly_v3_track_lyrics?on_conflict=owner_id,track_id", "POST", token, row, "resolution=merge-duplicates,return=minimal")
        "Lyrics synced."
    }

    suspend fun loadLyrics(token: String, trackId: String): String? = withContext(Dispatchers.IO) {
        val id = userId(token)
        val rows = JSONArray(request("/rest/v1/sonicly_v3_track_lyrics?select=lyrics_text&owner_id=eq." + id + "&track_id=eq." + enc(trackId) + "&limit=1", "GET", token))
        if (rows.length() == 0) null else rows.getJSONObject(0).optString("lyrics_text")
    }

    suspend fun saveTrackMetadata(token: String, trackId: String, title: String, artist: String, metadata: JSONObject): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("owner_id", id).put("track_id", trackId).put("title", title).put("artist", artist).put("metadata", metadata)
        request("/rest/v1/sonicly_v3_track_metadata?on_conflict=owner_id,track_id", "POST", token, row, "resolution=merge-duplicates,return=minimal")
        "Track metadata synced."
    }


    private fun uploadStorage(token: String, bucket: String, path: String, resolver: ContentResolver, uri: Uri, mimeType: String): String {
        val connection = (URL("$BASE/storage/v1/object/$bucket/$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20000
            readTimeout = 60000
            setRequestProperty("apikey", KEY)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", mimeType)
            setRequestProperty("x-upsert", "true")
            setChunkedStreamingMode(64 * 1024)
        }
        resolver.openInputStream(uri)?.use { input ->
            connection.outputStream.use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Unable to open the selected file.")
        val code = connection.responseCode
        val response = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        connection.disconnect()
        if (code !in 200..299) throw IllegalStateException("Media upload failed ($code): $response")
        return path
    }

    suspend fun uploadAvatar(token: String, resolver: ContentResolver, uri: Uri, mimeType: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val ext = mimeType.substringAfter('/', "jpg").substringBefore(';').take(8)
        val path = id + "/avatar-" + UUID.randomUUID() + "." + ext
        uploadStorage(token, "sonicly-avatars", path, resolver, uri, mimeType)
        request("/rest/v1/sonicly_profiles?user_id=eq.$id", "PATCH", token, JSONObject().put("avatar_path", path), "return=minimal")
        path
    }

    suspend fun uploadChatMedia(token: String, resolver: ContentResolver, uri: Uri, mimeType: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val ext = mimeType.substringAfter('/', "bin").substringBefore(';').take(8)
        val path = id + "/" + UUID.randomUUID() + "." + ext
        uploadStorage(token, "sonicly-chat-media", path, resolver, uri, mimeType)
        path
    }

    suspend fun sendMediaMessage(token: String, recipientId: String, path: String, mediaType: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val safeType = mediaType.takeIf { it in setOf("image", "video", "voice", "audio", "file") } ?: "file"
        val row = JSONObject().put("from_user_id", id).put("to_user_id", recipientId).put("body", "").put("media_path", path).put("media_type", safeType)
        request("/rest/v1/sonicly_messages", "POST", token, row, "return=minimal")
        "Attachment sent."
    }

    suspend fun sendGroupMediaMessage(token: String, groupId: String, path: String, mediaType: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val safeType = mediaType.takeIf { it in setOf("image", "video", "voice", "audio", "file") } ?: "file"
        val row = JSONObject().put("group_id", groupId).put("from_user_id", id).put("body", "").put("media_path", path).put("media_type", safeType)
        request("/rest/v1/sonicly_group_messages", "POST", token, row, "return=minimal")
        "Group attachment sent."
    }

    suspend fun signedMediaUrl(token: String, bucket: String, path: String): String = withContext(Dispatchers.IO) {
        val result = JSONObject(request("/storage/v1/object/sign/$bucket/$path", "POST", token, JSONObject().put("expiresIn", 3600)))
        val signed = result.optString("signedURL")
        if (signed.isBlank()) throw IllegalStateException("Unable to create a secure media link.")
        if (signed.startsWith("http")) signed else "$BASE/storage/v1$signed"
    }

    suspend fun saveChatWallpaper(token: String, resolver: ContentResolver, uri: Uri, mimeType: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val ext = mimeType.substringAfter('/', "jpg").substringBefore(';').take(8)
        val path = id + "/wallpaper-" + UUID.randomUUID() + "." + ext
        uploadStorage(token, "sonicly-wallpapers", path, resolver, uri, mimeType)
        request("/rest/v1/sonicly_chat_settings?on_conflict=user_id", "POST", token,
            JSONObject().put("user_id", id).put("wallpaper_path", path), "resolution=merge-duplicates,return=minimal")
        path
    }


    suspend fun chatWallpaper(token: String): String? = withContext(Dispatchers.IO) {
        val id = userId(token)
        val rows = JSONArray(request("/rest/v1/sonicly_chat_settings?select=wallpaper_path&user_id=eq.$id&limit=1", "GET", token))
        if (rows.length() == 0) null else rows.getJSONObject(0).optString("wallpaper_path").takeIf { it.isNotBlank() }
    }


    suspend fun syncCloudPlaylist(token: String, name: String, tracks: JSONArray, cloudId: String?): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("owner_id", id).put("name", name.trim().take(100)).put("track_ids", tracks).put("is_shared", true)
        if (cloudId.isNullOrBlank()) {
            val response = request("/rest/v1/sonicly_playlists?select=id", "POST", token, row, "return=representation")
            JSONArray(response).getJSONObject(0).getString("id")
        } else {
            request("/rest/v1/sonicly_playlists?id=eq.$cloudId", "PATCH", token, row, "return=minimal")
            cloudId
        }
    }

    suspend fun createPlaylistInvite(token: String, playlistId: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val code = UUID.randomUUID().toString().replace("-", "").take(12).uppercase()
        request("/rest/v1/sonicly_playlist_invites", "POST", token,
            JSONObject().put("code", code).put("playlist_id", playlistId).put("inviter_id", id), "return=minimal")
        code
    }

    suspend fun redeemPlaylistInvite(token: String, code: String): String = withContext(Dispatchers.IO) {
        request("/rest/v1/rpc/sonicly_redeem_playlist_invite", "POST", token, JSONObject().put("p_code", code.trim()))
        "Collaborative playlist joined."
    }

    suspend fun cloudPlaylists(token: String): JSONArray = withContext(Dispatchers.IO) {
        JSONArray(request("/rest/v1/sonicly_playlists?select=id,name,owner_id,artists,cover_path,track_ids,is_shared,updated_at&order=updated_at.desc", "GET", token))
    }

    suspend fun saveTrackChapters(token: String, trackUuid: String, chapters: JSONArray): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("track_id", trackUuid).put("owner_id", id).put("chapters", chapters)
        request("/rest/v1/sonicly_track_chapters?on_conflict=track_id", "POST", token, row, "resolution=merge-duplicates,return=minimal")
        "Chapters synced."
    }

    suspend fun loadTrackChapters(token: String, trackUuid: String): JSONArray? = withContext(Dispatchers.IO) {
        val id = userId(token)
        val rows = JSONArray(request("/rest/v1/sonicly_track_chapters?select=chapters&track_id=eq.$trackUuid&owner_id=eq.$id&limit=1", "GET", token))
        if (rows.length() == 0) null else rows.getJSONObject(0).optJSONArray("chapters")
    }

    suspend fun blockFriend(token: String, friendId: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val body = JSONObject().put("user_id", id).put("friend_id", friendId).put("status", "blocked").put("blocked", true)
        request("/rest/v1/sonicly_friendships?on_conflict=user_id,friend_id", "POST", token, body, "resolution=merge-duplicates,return=minimal")
        "Account blocked."
    }
}
