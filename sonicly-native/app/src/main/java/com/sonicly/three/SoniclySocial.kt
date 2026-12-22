package com.sonicly.three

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
        val row = JSONObject().put("from_user_id", id).put("to_user_id", recipientId).put("body", body.trim().take(4000)).put("media_type", "text")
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
            JSONObject().put("group_id", groupId).put("user_id", id).put("role", "owner"), "return=minimal")
        groupId
    }

    suspend fun groups(token: String): JSONArray = withContext(Dispatchers.IO) {
        val id = userId(token)
        JSONArray(request("/rest/v1/sonicly_groups?select=id,name,owner_id,created_at&owner_id=eq." + id + "&order=created_at.desc", "GET", token))
    }

    suspend fun sendGroupMessage(token: String, groupId: String, body: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val row = JSONObject().put("group_id", groupId).put("from_user_id", id).put("body", body.trim().take(4000)).put("media_type", "text")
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

    suspend fun blockFriend(token: String, friendId: String): String = withContext(Dispatchers.IO) {
        val id = userId(token)
        val body = JSONObject().put("user_id", id).put("friend_id", friendId).put("status", "blocked").put("blocked", true)
        request("/rest/v1/sonicly_friendships?on_conflict=user_id,friend_id", "POST", token, body, "resolution=merge-duplicates,return=minimal")
        "Account blocked."
    }
}
