package com.sonicly.three

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

internal object SoniclyCloud {
    private const val BASE = "https://rbaapbxwsejffmomiqgl.supabase.co"
    private const val KEY = "sb_publishable_xAfwG92-iPeYEUONl4Zskw_xnaDo5Zv"

    data class AuthResult(
        val token: String?,
        val email: String?,
        val message: String,
        val refreshToken: String? = null,
        val expiresAt: Long = 0L,
        val userId: String? = null
    )

    data class GoogleOAuthLaunch(val authorizationUrl: String, val codeVerifier: String)

    private fun authResult(response: JSONObject, fallbackEmail: String?, message: String): AuthResult {
        val session = response.optJSONObject("session") ?: response
        val user = response.optJSONObject("user") ?: session.optJSONObject("user") ?: response
        val token = session.optString("access_token").takeIf { it.isNotBlank() }
        val email = user.optString("email").takeIf { it.isNotBlank() } ?: fallbackEmail
        val refresh = session.optString("refresh_token").takeIf { it.isNotBlank() }
        val expiresAt = session.optLong("expires_at").takeIf { it > 0L }
            ?: (System.currentTimeMillis() / 1000L + session.optLong("expires_in", 3600L))
        val userId = user.optString("id").takeIf { it.isNotBlank() }
        return AuthResult(token, email, message, refresh, expiresAt, userId)
    }

    fun buildGoogleOAuthLaunch(redirectUri: String): GoogleOAuthLaunch {
        val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(random, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val challengeBytes = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.encodeToString(challengeBytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val redirect = URLEncoder.encode(redirectUri, "UTF-8")
        val url = "$BASE/auth/v1/authorize?provider=google&redirect_to=$redirect&code_challenge=$challenge&code_challenge_method=s256&apikey=$KEY"
        return GoogleOAuthLaunch(url, verifier)
    }

    suspend fun exchangeGoogleCode(code: String, verifier: String): AuthResult = withContext(Dispatchers.IO) {
        require(code.isNotBlank() && verifier.length in 43..128) { "The Google sign-in callback was incomplete. Please try again." }
        val response = JSONObject(request(
            "/auth/v1/token?grant_type=pkce", "POST",
            body = JSONObject().put("auth_code", code).put("code_verifier", verifier)
        ))
        val result = authResult(response, null, "Google sign-in successful.")
        require(!result.token.isNullOrBlank()) { "Google sign-in did not return an active session." }
        result
    }

    suspend fun refreshSession(refreshToken: String): AuthResult = withContext(Dispatchers.IO) {
        require(refreshToken.isNotBlank()) { "Your sign-in session expired. Please sign in again." }
        val response = JSONObject(request(
            "/auth/v1/token?grant_type=refresh_token", "POST",
            body = JSONObject().put("refresh_token", refreshToken)
        ))
        authResult(response, null, "Your Sonicly session was refreshed.")
    }

    suspend fun signOut(token: String) = withContext(Dispatchers.IO) {
        if (token.isNotBlank()) request("/auth/v1/logout", "POST", token = token)
    }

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
        val parsed = authResult(
            response,
            email.trim(),
            if (create) "Account created. Check your email to confirm it, then sign in."
            else "Signed in successfully."
        )
        if (create && parsed.token == null) parsed
        else parsed.copy(message = "Signed in as ${parsed.email ?: email.trim()}.")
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
