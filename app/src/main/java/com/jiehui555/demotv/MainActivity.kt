package com.jiehui555.demotv

import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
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
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError

private class Channel(val name: String, val page: Uri) {
    fun matches(uri: Uri) = uri.scheme == page.scheme && uri.encodedAuthority == page.encodedAuthority &&
        uri.encodedPath == page.encodedPath && uri.encodedQuery == page.encodedQuery
}

private const val PLAYER_TIMEOUT_MS = 30_000L
private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64; rv:144.0) Gecko/20100101 Firefox/144.0"
private const val EXTENSION_URI = "resource://android/assets/extensions/demotv/"
// GeckoView 内置原生消息通道的名称固定为 browser
private const val MESSAGING_NAME = "browser"

private val channels = listOf(
    Channel("广东卫视", "https://www.gdtv.cn/tvChannelDetail/43".toUri()),
    Channel("广东珠江", "https://www.gdtv.cn/tvChannelDetail/44".toUri()),
    Channel("大湾区卫视", "https://www.gdtv.cn/tvChannelDetail/51".toUri()),
)

class MainActivity : ComponentActivity() {
    private lateinit var screen: FrameLayout
    private lateinit var geckoRuntime: GeckoRuntime
    private lateinit var geckoSession: GeckoSession
    private lateinit var geckoView: GeckoView
    private lateinit var cover: FrameLayout
    private lateinit var loading: TextView
    private lateinit var retry: Button
    private lateinit var drawer: View
    private lateinit var channelRows: LinearLayout
    private lateinit var audioManager: AudioManager
    private val drawerBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeDrawer()
    }
    private var currentChannel: Channel? = null
    private var channelIndex = 0
    private var loadId = 0L
    private var extensionReady = false
    private var started = false
    private val loadTimeout = Runnable { finishLoading(loadId, false) }

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val channel = currentChannel ?: return null
            if (request.uri.startsWith("about:")) return null
            if (channel.matches(request.uri.toUri())) return null
            return GeckoResult.fromValue(AllowOrDeny.DENY)
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError,
        ): GeckoResult<String>? {
            val channel = currentChannel
            if (channel != null && uri != null && channel.matches(uri.toUri())) {
                runOnUiThread { finishLoading(loadId, false) }
            }
            return null
        }
    }

    private val permissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int> = GeckoResult.fromValue(
            when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                else -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            },
        )
    }

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val json = message as? JSONObject ?: return
            if (json.optBoolean("ready")) runOnUiThread { finishLoading(loadId, true) }
        }
    }

    private val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            port.setDelegate(portDelegate)
        }
    }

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
        geckoRuntime = GeckoRuntime.create(this)
        geckoSession = GeckoSession()
        geckoSession.settings.userAgentOverride = DESKTOP_UA
        geckoSession.navigationDelegate = navigationDelegate
        geckoSession.permissionDelegate = permissionDelegate
        geckoSession.open(geckoRuntime)
        geckoRuntime.webExtensionController.installBuiltIn(EXTENSION_URI).accept(
            { extension ->
                extension?.setMessageDelegate(messageDelegate, MESSAGING_NAME)
                extensionReady = true
                if (started) openLivePage()
            },
            { error ->
                android.util.Log.w("demotv", "extension install failed", error)
                extensionReady = true
                if (started) openLivePage()
            },
        )
        geckoView = GeckoView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusableInTouchMode = true
            setSession(geckoSession)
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
            setOnClickListener { openLivePage() }
        }
        cover.addView(loading, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        cover.addView(retry, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        screen.addView(geckoView)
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
        geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        cover.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        drawer.visibility = View.VISIBLE
        drawerBack.isEnabled = true
        channelRows.getChildAt(channelIndex).requestFocus()
    }

    private fun closeDrawer() {
        drawer.visibility = View.GONE
        drawerBack.isEnabled = false
        cover.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        if (!cover.isShown) geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        when {
            retry.isShown -> retry.requestFocus()
            cover.isShown -> cover.requestFocus()
            else -> geckoView.requestFocus()
        }
    }

    private fun openLivePage() {
        val channel = channels[channelIndex]
        val channelName = channel.name
        val id = ++loadId
        currentChannel = channel
        cover.removeCallbacks(loadTimeout)
        loading.text = getString(R.string.live_loading, channelName)
        retry.text = getString(R.string.live_retry, channelName)
        loading.visibility = View.VISIBLE
        retry.visibility = View.GONE
        cover.visibility = View.VISIBLE
        geckoView.isFocusable = false
        cover.requestFocus()
        geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        cover.postDelayed(loadTimeout, PLAYER_TIMEOUT_MS)
        geckoSession.loadUri(channel.page.toString())
    }

    private fun finishLoading(id: Long, ready: Boolean) {
        if (id != loadId) return
        ++loadId
        cover.removeCallbacks(loadTimeout)
        if (ready) {
            cover.visibility = View.GONE
            geckoView.isFocusableInTouchMode = true
            if (!drawer.isShown) {
                geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                geckoView.requestFocus()
            }
        } else {
            geckoSession.loadUri("about:blank")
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
        started = true
        if (extensionReady) openLivePage()
    }

    override fun onStop() {
        started = false
        if (drawer.isShown) closeDrawer()
        ++loadId
        cover.removeCallbacks(loadTimeout)
        geckoSession.loadUri("about:blank")
        super.onStop()
    }

    override fun onDestroy() {
        screen.removeView(geckoView)
        geckoView.releaseSession()
        geckoSession.close()
        super.onDestroy()
    }
}
