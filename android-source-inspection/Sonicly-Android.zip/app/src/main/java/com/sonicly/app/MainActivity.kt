package com.sonicly.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 501

    companion object {
        private const val SONICLY_URL = "https://sonicly-cvyk86.v2.appdeploy.ai/"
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
        webView.onResume()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
