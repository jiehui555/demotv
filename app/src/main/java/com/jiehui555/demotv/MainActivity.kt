package com.jiehui555.demotv

import android.annotation.SuppressLint
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

private class Channel(val name: String, val page: Uri) {
    fun matches(uri: Uri) = uri.scheme == page.scheme && uri.encodedAuthority == page.encodedAuthority &&
        uri.encodedPath == page.encodedPath && uri.encodedQuery == page.encodedQuery

    companion object {
        fun load(directory: File?): List<Channel> {
            if (directory == null) return emptyList()
            return try {
                val entries = JSONArray(File(directory, "channels.json").readText())
                buildList {
                    for (index in 0 until entries.length()) {
                        val entry = entries.getJSONObject(index)
                        val name = (entry.opt("name") as? String)?.trim().orEmpty()
                        val url = entry.opt("url") as? String ?: return emptyList()
                        val page = url.trim().toUri()
                        if (name.isEmpty() || page.scheme != "https" || page.host.isNullOrBlank() ||
                            page.userInfo != null || url.any { it.isWhitespace() || it == '\\' }) return emptyList()
                        add(Channel(name, page))
                    }
                }
            } catch (_: IOException) {
                emptyList()
            } catch (_: JSONException) {
                emptyList()
            }
        }
    }
}

private const val PLAYER_TIMEOUT_MS = 30_000L

class MainActivity : ComponentActivity() {
    private lateinit var screen: FrameLayout
    private lateinit var webView: WebView
    private lateinit var cover: FrameLayout
    private lateinit var loading: TextView
    private lateinit var retry: Button
    private lateinit var drawer: View
    private lateinit var channelRows: LinearLayout
    private lateinit var audioManager: AudioManager
    private val drawerBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeDrawer()
    }
    private var channels: List<Channel> = emptyList()
    private var channelIndex = 0
    private var loadId = 0L
    private val loadTimeout = Runnable { finishLoading(loadId, false) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioManager = getSystemService(AudioManager::class.java)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        screen = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                handleRemoteKey(event) || super.dispatchKeyEvent(event)
        }.apply { setBackgroundColor(Color.BLACK) }
        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusableInTouchMode = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                // The mobile site redirects away from the TV channel player.
                userAgentString = userAgentString.replaceBefore("AppleWebKit/", "Mozilla/5.0 (X11; Linux x86_64) ")
                    .replace("Version/4.0 ", "").replace(" Mobile ", " ")
                useWideViewPort = true
                loadWithOverviewMode = true
                allowFileAccess = false
                allowContentAccess = false
            }
        }
        cover = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusableInTouchMode = true
        }
        loading = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        retry = Button(this).apply {
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener { loadChannels() }
        }
        cover.addView(loading, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        cover.addView(retry, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        screen.addView(webView)
        screen.addView(cover)
        drawer = layoutInflater.inflate(R.layout.channel_drawer, screen, false)
        channelRows = drawer.findViewById(R.id.channel_rows)
        drawer.setOnClickListener { closeDrawer() }
        drawer.isFocusable = false
        screen.addView(drawer)
        onBackPressedDispatcher.addCallback(this, drawerBack)
        setContentView(screen)
    }

    private fun openDrawer() {
        if (channels.isEmpty()) return
        channelRows.removeAllViews()
        channels.forEachIndexed { index, channel ->
            val row = layoutInflater.inflate(R.layout.channel_row, channelRows, false)
            val current = index == channelIndex
            row.findViewById<TextView>(R.id.channel_name).text = channel.name
            row.findViewById<TextView>(R.id.channel_current_label).visibility = if (current) View.VISIBLE else View.GONE
            row.contentDescription = if (current) getString(R.string.channel_current_description, channel.name) else channel.name
            row.setOnClickListener {
                closeDrawer()
                if (index != channelIndex) {
                    channelIndex = index
                    openLivePage()
                }
            }
            channelRows.addView(row)
        }
        webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        cover.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        drawer.visibility = View.VISIBLE
        drawerBack.isEnabled = true
        channelRows.getChildAt(channelIndex).requestFocus()
    }

    private fun closeDrawer() {
        drawer.visibility = View.GONE
        drawerBack.isEnabled = false
        cover.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        if (!cover.isShown) webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        when {
            retry.isShown -> retry.requestFocus()
            cover.isShown -> cover.requestFocus()
            else -> webView.requestFocus()
        }
    }

    private fun loadChannels() {
        channels = Channel.load(getExternalFilesDir(null))
        if (channels.isEmpty()) {
            cover.visibility = View.VISIBLE
            loading.visibility = View.GONE
            webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            retry.setText(R.string.live_config_retry)
            retry.visibility = View.VISIBLE
            retry.requestFocus()
            return
        }
        channelIndex = channelIndex.coerceAtMost(channels.lastIndex)
        openLivePage()
    }

    private fun openLivePage() {
        val channel = channels[channelIndex]
        val channelName = channel.name
        val id = ++loadId
        cover.removeCallbacks(loadTimeout)
        loading.text = getString(R.string.live_loading, channelName)
        retry.text = getString(R.string.live_retry, channelName)
        loading.visibility = View.VISIBLE
        retry.visibility = View.GONE
        cover.visibility = View.VISIBLE
        webView.isFocusable = false
        cover.requestFocus()
        webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && !channel.matches(request.url)

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (channel.matches(url.toUri())) checkPlayer(id, channel)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && channel.matches(request.url)) finishLoading(id, false)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && channel.matches(request.url)) finishLoading(id, false)
            }
        }
        cover.postDelayed(loadTimeout, PLAYER_TIMEOUT_MS)
        webView.loadUrl(channel.page.toString())
    }

    private fun checkPlayer(id: Long, channel: Channel) {
        if (id != loadId) return
        val expectedPage = JSONObject.quote(channel.page.toString())
        webView.evaluateJavascript("(location.href.split('#')[0] === new URL($expectedPage).href.split('#')[0]) && $playerReady") { ready ->
            if (id != loadId) return@evaluateJavascript
            if (ready == "true") {
                webView.postVisualStateCallback(id, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) = finishLoading(requestId, true)
                })
            } else {
                webView.postDelayed({ checkPlayer(id, channel) }, 150L)
            }
        }
    }

    private fun finishLoading(id: Long, ready: Boolean) {
        if (id != loadId) return
        ++loadId
        cover.removeCallbacks(loadTimeout)
        if (ready) {
            cover.visibility = View.GONE
            webView.isFocusableInTouchMode = true
            if (!drawer.isShown) {
                webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                webView.requestFocus()
            }
        } else {
            webView.loadUrl("about:blank")
            loading.visibility = View.GONE
            retry.visibility = View.VISIBLE
            if (!drawer.isShown) retry.requestFocus()
        }
    }

    private fun handleRemoteKey(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                if (!drawer.isShown) {
                    openDrawer()
                } else {
                    val step = if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                    val focused = channelRows.indexOfChild(channelRows.focusedChild)
                    val next = (focused + step + channels.size) % channels.size
                    channelRows.getChildAt(next).requestFocus()
                }
            }
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val adjust = if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    AudioManager.ADJUST_RAISE
                } else {
                    AudioManager.ADJUST_LOWER
                }
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, adjust, AudioManager.FLAG_SHOW_UI)
            }
            return true
        }
        if (drawer.isShown || cover.isShown) return false
        // Swallow confirm on the playing page so the player cannot toggle pause.
        return event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
    }

    override fun onStart() {
        super.onStart()
        webView.onResume()
        loadChannels()
    }

    override fun onStop() {
        if (drawer.isShown) closeDrawer()
        ++loadId
        cover.removeCallbacks(loadTimeout)
        webView.loadUrl("about:blank")
        webView.onPause()
        super.onStop()
    }

    override fun onDestroy() {
        screen.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}

private const val playerReady = """
(function() {
    if (!document.head) return false;
    if (!document.getElementById('demotv-player-style')) {
        var style = document.createElement('style');
        style.id = 'demotv-player-style';
        style.textContent = '#J_prismPlayer { position:fixed !important; top:0 !important; left:0 !important; width:100vw !important; height:100vh !important; z-index:2147483647 !important; background:black; }' +
            '#J_prismPlayer video { width:100% !important; height:100% !important; object-fit:contain !important; }';
        document.head.appendChild(style);
    }
    var video = document.querySelector('#J_prismPlayer video');
    if (!video || video.paused || video.readyState < 2 || !video.videoWidth) return false;
    var box = video.getBoundingClientRect();
    if (Math.abs(box.left) > 1 || Math.abs(box.top) > 1 ||
        Math.abs(box.width - innerWidth) > 1 || Math.abs(box.height - innerHeight) > 1) return false;
    if (!video.requestVideoFrameCallback) return video.currentTime > 0;
    if (video.demoTvFrameReady === undefined) {
        video.demoTvFrameReady = false;
        video.requestVideoFrameCallback(function() { video.demoTvFrameReady = true; });
    }
    return video.demoTvFrameReady;
})();
"""
