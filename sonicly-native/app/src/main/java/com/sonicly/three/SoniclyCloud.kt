package com.sonicly.three

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object SoniclyCloud {
    private const val BASE = "https://rbaapbxwsejffmomiqgl.supabase.co"
    private const val KEY = "sb_publishable_xAfwG92-iPeYEUONl4Zskw_xnaDo5Zv"

    data class AuthResult(val token: String?, val email: String?, val message: String)

    private fun request(path: String, method: String, token: String? = null, body: JSONObject? = null, prefer: String? = null): String {
        val connection = (URL("$BASE$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("apikey", KEY)
            setRequestProperty("Authorization", "Bearer ${token ?: KEY}")
            setRequestProperty("Content-Type", "application/json")
            if (prefer != null) setRequestProperty("Prefer", prefer)
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
        connection.disconnect()
        if (code !in 200..299) {
            val message = try { JSONObject(response).optString("msg", JSONObject(response).optString("message", JSONObject(response).optString("error_description", response))) } catch (_: Exception) { response }
            throw IllegalStateException(if (message.isBlank()) "Cloud request failed ($code)" else message)
        }
        return response
    }

    suspend fun authenticate(email: String, password: String, create: Boolean): AuthResult = withContext(Dispatchers.IO) {
        require(email.contains("@") && password.length >= 6) { "Enter a valid email and a password with at least 6 characters." }
        val path = if (create) "/auth/v1/signup" else "/auth/v1/token?grant_type=password"
        val response = JSONObject(request(path, "POST", body = JSONObject().put("email", email.trim()).put("password", password)))
        val session = response.optJSONObject("session") ?: response
        val token = session.optString("access_token").takeIf { it.isNotBlank() }
        val user = response.optJSONObject("user") ?: response
        AuthResult(token, user.optString("email", email), if (token == null) "Account created. Check your email to confirm it, then sign in." else "Signed in as ${user.optString("email", email)}.")
    }

    suspend fun uploadBackup(token: String, data: JSONObject): String = withContext(Dispatchers.IO) {
        val user = JSONObject(request("/auth/v1/user", "GET", token))
        val userId = user.getString("id")
        val row = JSONObject().put("user_id", userId).put("schema_version", 1).put("backup_data", data).put("device_label", "Sonicly 3.0 Android")
        request("/rest/v1/sonicly_v3_backups", "POST", token, row, "return=minimal")
        "Cloud backup saved."
    }

    suspend fun downloadBackup(token: String): JSONObject = withContext(Dispatchers.IO) {
        val response = request("/rest/v1/sonicly_v3_backups?select=backup_data,created_at&order=created_at.desc&limit=1", "GET", token)
        val rows = JSONArray(response)
        if (rows.length() == 0) throw IllegalStateException("No cloud backup exists for this account yet.")
        rows.getJSONObject(0).getJSONObject("backup_data")
    }
}
