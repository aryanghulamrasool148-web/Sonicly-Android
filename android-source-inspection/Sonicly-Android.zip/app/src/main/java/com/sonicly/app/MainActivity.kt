package com.sonicly.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.util.Base64
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 501
    private val musicFolderRequestCode = 502
    private val storageExecutor = Executors.newSingleThreadExecutor()
    private var webPlaybackServiceStarted = false
    private var pendingWebPermissionRequest: PermissionRequest? = null
    private var pendingWebPermissionNames: Array<String> = emptyArray()
    private val webPermissionRequestCode = 503

    companion object {
        @Volatile private var activeActivity: MainActivity? = null

        fun dispatchNativeMediaAction(action: String, positionMs: Long = 0L) {
            val activity = activeActivity ?: return
            activity.runOnUiThread {
                val safeAction = JSONObject.quote(action)
                activity.webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('sonicly-native-media-action',{detail:{action:" + safeAction + ",position:" + (positionMs / 1000.0) + "}}));",
                    null
                )
            }
        }

        private const val SONICLY_URL = "https://sonicly-cvyk86.v2.appdeploy.ai/"
        private const val STORAGE_PREFS = "sonicly_phone_storage"
        private const val TREE_URI_KEY = "music_tree_uri"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }

        webView = WebView(this)
        webView.layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
        }
        webView.addJavascriptInterface(SoniclyBridge(), "SoniclyAndroid")
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val requested = request.resources
                    val permissions = mutableListOf<String>()
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in requested) {
                        permissions += Manifest.permission.RECORD_AUDIO
                    }
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in requested) {
                        permissions += Manifest.permission.CAMERA
                    }
                    if (permissions.isEmpty()) {
                        request.deny()
                        return@runOnUiThread
                    }
                    val missing = permissions.distinct().filter {
                        ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isEmpty()) {
                        request.grant(requested)
                    } else if (pendingWebPermissionRequest == null) {
                        pendingWebPermissionRequest = request
                        pendingWebPermissionNames = missing.toTypedArray()
                        ActivityCompat.requestPermissions(this@MainActivity, pendingWebPermissionNames, webPermissionRequestCode)
                    } else {
                        request.deny()
                    }
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingWebPermissionRequest == request) {
                    pendingWebPermissionRequest = null
                    pendingWebPermissionNames = emptyArray()
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    startActivityForResult(fileChooserParams.createIntent(), fileChooserRequestCode)
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return if (uri.scheme == "https" && uri.host == Uri.parse(SONICLY_URL).host) {
                    false
                } else if (uri.scheme == "https" || uri.scheme == "http") {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } else {
                    true
                }
            }
        }

        setContentView(webView)
        if (savedInstanceState != null) webView.restoreState(savedInstanceState)
        else webView.loadUrl(SONICLY_URL)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    inner class SoniclyBridge {
        @JavascriptInterface
        fun updateWebPlayback(title: String, artist: String, playing: Boolean, position: Double, duration: Double) {
            val intent = Intent(this@MainActivity, MusicPlaybackService::class.java)
                .setAction(MusicPlaybackService.ACTION_WEB_STATE)
                .putExtra(MusicPlaybackService.EXTRA_TITLE, title)
                .putExtra(MusicPlaybackService.EXTRA_ARTIST, artist)
                .putExtra(MusicPlaybackService.EXTRA_WEB_PLAYING, playing)
                .putExtra(MusicPlaybackService.EXTRA_WEB_POSITION, (position.coerceAtLeast(0.0) * 1000).toLong())
                .putExtra(MusicPlaybackService.EXTRA_WEB_DURATION, (duration.coerceAtLeast(0.0) * 1000).toLong())
            try {
                if (!webPlaybackServiceStarted) {
                    ContextCompat.startForegroundService(this@MainActivity, intent)
                    webPlaybackServiceStarted = true
                } else startService(intent)
            } catch (_: Exception) { webPlaybackServiceStarted = false }
        }

        @JavascriptInterface
        fun play(url: String, title: String, artist: String, chaptersJson: String) {
            val intent = Intent(this@MainActivity, MusicPlaybackService::class.java)
                .setAction(MusicPlaybackService.ACTION_PLAY)
                .putExtra(MusicPlaybackService.EXTRA_URL, url)
                .putExtra(MusicPlaybackService.EXTRA_TITLE, title)
                .putExtra(MusicPlaybackService.EXTRA_ARTIST, artist)
                .putExtra(MusicPlaybackService.EXTRA_CHAPTERS, chaptersJson)
            ContextCompat.startForegroundService(this@MainActivity, intent)
        }

        @JavascriptInterface
        fun pause() = sendPlayerAction(MusicPlaybackService.ACTION_PAUSE)

        @JavascriptInterface
        fun resume() = sendPlayerAction(MusicPlaybackService.ACTION_TOGGLE)

        @JavascriptInterface
        fun seekTo(seconds: Double) {
            val intent = Intent(this@MainActivity, MusicPlaybackService::class.java)
                .setAction(MusicPlaybackService.ACTION_SEEK)
                .putExtra(MusicPlaybackService.EXTRA_POSITION, (seconds.coerceAtLeast(0.0) * 1000).toLong())
            ContextCompat.startForegroundService(this@MainActivity, intent)
        }

        @JavascriptInterface
        fun setChapters(chaptersJson: String) {
            val intent = Intent(this@MainActivity, MusicPlaybackService::class.java)
                .setAction(MusicPlaybackService.ACTION_SET_CHAPTERS)
                .putExtra(MusicPlaybackService.EXTRA_CHAPTERS, chaptersJson)
            ContextCompat.startForegroundService(this@MainActivity, intent)
        }

        @JavascriptInterface
        fun requestOverlayPermission() {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity)) {
                    val packageIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    try {
                        startActivity(packageIntent)
                    } catch (_: Exception) {
                        try {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                        } catch (_: Exception) {
                            Toast.makeText(this@MainActivity, "Settings > Apps > Sonicly > Display over other apps", Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    Toast.makeText(this@MainActivity, "Display over other apps is already allowed", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun openNotificationSettings() {
            runOnUiThread {
                try {
                    val channelIntent = if (Build.VERSION.SDK_INT >= 26) {
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, MusicPlaybackService.CHANNEL_ID)
                    } else {
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    }
                    startActivity(channelIntent)
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    }
                }
            }
        }

        @JavascriptInterface
        fun openStorageAccessSettings() {
            chooseMusicFolder()
        }

        @JavascriptInterface
        fun hasMusicFolder(): Boolean =
            !getSharedPreferences(STORAGE_PREFS, MODE_PRIVATE).getString(TREE_URI_KEY, null).isNullOrBlank()

        @JavascriptInterface
        fun chooseMusicFolder() {
            runOnUiThread {
                try {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
                    }
                    startActivityForResult(intent, musicFolderRequestCode)
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Phone folder picker is unavailable", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun savePlaylistFile(playlistName: String, fileName: String, mimeType: String, base64Data: String) {
            val rawTree = getSharedPreferences(STORAGE_PREFS, MODE_PRIVATE).getString(TREE_URI_KEY, null)
            if (rawTree.isNullOrBlank()) {
                notifyStorageResult(false, fileName, "Choose a phone folder first.")
                return
            }
            storageExecutor.execute {
                try {
                    val treeUri = Uri.parse(rawTree)
                    val soniclyFolder = findOrCreateDirectory(treeUri, treeUri, "Sonicly")
                    val playlistsFolder = findOrCreateDirectory(treeUri, soniclyFolder, "Playlists")
                    val safePlaylist = safeName(playlistName).ifBlank { "Playlist" }
                    val targetFolder = findOrCreateDirectory(treeUri, playlistsFolder, safePlaylist)
                    val safeFile = safeName(fileName).ifBlank { "audio-file" }
                    val contentType = mimeType.ifBlank { "application/octet-stream" }
                    val target = DocumentsContract.createDocument(contentResolver, targetFolder, contentType, safeFile)
                        ?: throw IllegalStateException("Android could not create the audio file")
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    contentResolver.openOutputStream(target, "w")?.use { it.write(bytes) }
                        ?: throw IllegalStateException("Android could not write the audio file")
                    notifyStorageResult(true, safeFile, "Saved to Music/Sonicly/Playlists/$safePlaylist")
                } catch (e: Exception) {
                    notifyStorageResult(false, fileName, e.message ?: "Could not save this file to phone storage.")
                }
            }
        }

        @JavascriptInterface
        fun getState(): String {
            val prefs = getSharedPreferences("sonicly_player_state", MODE_PRIVATE)
            return JSONObject()
                .put("position", prefs.getLong("position", 0L))
                .put("duration", prefs.getLong("duration", 0L))
                .put("playing", prefs.getBoolean("playing", false))
                .toString()
        }

        private fun sendPlayerAction(action: String) {
            val intent = Intent(this@MainActivity, MusicPlaybackService::class.java).setAction(action)
            ContextCompat.startForegroundService(this@MainActivity, intent)
        }
    }

    private fun safeName(value: String): String =
        value.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(100)

    private fun findOrCreateDirectory(treeUri: Uri, parentUri: Uri, name: String): Uri {
        val parentId = if (DocumentsContract.isTreeUri(parentUri)) DocumentsContract.getTreeDocumentId(parentUri) else DocumentsContract.getDocumentId(parentUri)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        contentResolver.query(
            children,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null, null, null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val typeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (cursor.getString(nameColumn) == name &&
                    cursor.getString(typeColumn) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idColumn))
                }
            }
        }
        return DocumentsContract.createDocument(
            contentResolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name
        ) ?: throw IllegalStateException("Could not create the $name folder")
    }

    private fun notifyStorageResult(ok: Boolean, fileName: String, message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            val detail = JSONObject()
                .put("ok", ok)
                .put("fileName", fileName)
                .put("message", message)
            webView.evaluateJavascript(
                "window.dispatchEvent(new CustomEvent('sonicly-storage-result',{detail:$detail}));",
                null
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == webPermissionRequestCode) {
            val request = pendingWebPermissionRequest
            val allGranted = pendingWebPermissionNames.all { permission ->
                ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
            }
            pendingWebPermissionRequest = null
            pendingWebPermissionNames = emptyArray()
            if (request != null) {
                if (allGranted) request.grant(request.resources) else request.deny()
            }
        }
    }

    @Deprecated("Deprecated in Android API; retained for WebView file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequestCode) {
            val callback = filePathCallback ?: return
            val results = if (resultCode == RESULT_OK && data != null) {
                val clipData = data.clipData
                when {
                    clipData != null -> Array(clipData.itemCount) { index -> clipData.getItemAt(index).uri }
                    data.data != null -> arrayOf(data.data!!)
                    else -> null
                }
            } else null
            callback.onReceiveValue(results)
            filePathCallback = null
        } else if (requestCode == musicFolderRequestCode) {
            if (resultCode == RESULT_OK && data?.data != null) {
                val uri = data.data!!
                val flags = data.flags and
                    (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                try {
                    contentResolver.takePersistableUriPermission(uri, flags)
                    getSharedPreferences(STORAGE_PREFS, MODE_PRIVATE).edit()
                        .putString(TREE_URI_KEY, uri.toString()).apply()
                    webView.evaluateJavascript(
                        "window.dispatchEvent(new CustomEvent('sonicly-folder-selected',{detail:{ready:true}}));",
                        null
                    )
                    Toast.makeText(this, "Sonicly phone folder connected", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Could not keep access to this folder", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        activeActivity = this
        webView.onResume()
        if (Build.VERSION.SDK_INT >= 26 && !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Enable Sonicly notifications")
                .setMessage("Allow notifications so your music controls appear in the OPPO notification drawer while music is playing.")
                .setPositiveButton("Open settings") { _, _ ->
                    try {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        startActivity(intent)
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    }
                }
                .setNegativeButton("Not now", null)
                .show()
        }
    }

    override fun onDestroy() {
        pendingWebPermissionRequest?.deny()
        pendingWebPermissionRequest = null
        if (activeActivity === this) activeActivity = null
        storageExecutor.shutdownNow()
        webView.destroy()
        super.onDestroy()
    }
}
