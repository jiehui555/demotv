package com.jiehui555.demotv

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebRequestError

private class Channel(val name: String, val page: Uri) {
    fun matches(uri: Uri) = uri.scheme == page.scheme && uri.encodedAuthority == page.encodedAuthority &&
        uri.encodedPath == page.encodedPath && uri.encodedQuery == page.encodedQuery
}

private const val PLAYER_TIMEOUT_MS = 30_000L
private val AUTO_RETRY_DELAYS_MS = longArrayOf(5_000L, 15_000L, 30_000L)
private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64; rv:144.0) Gecko/20100101 Firefox/144.0"

private val channels = listOf(
    Channel("广东卫视", "https://www.gdtv.cn/tvChannelDetail/43".toUri()),
    Channel("广东珠江", "https://www.gdtv.cn/tvChannelDetail/44".toUri()),
    Channel("大湾区卫视", "https://www.gdtv.cn/tvChannelDetail/51".toUri()),
    Channel("广东台经典剧", "https://www.gdtv.cn/tvChannelDetail/100".toUri()),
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
    private val touchDevice: Boolean by lazy {
        resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK !=
            Configuration.UI_MODE_TYPE_TELEVISION &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    private val edgeWidthPx: Int by lazy { (32 * resources.displayMetrics.density).toInt() }
    private val volumeStepPx: Float by lazy { 24 * resources.displayMetrics.density }
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var volumeSteps = 0
    private var touchConsumed = false
    private val drawerBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeDrawer()
    }
    private var currentChannel: Channel? = null
    private var channelIndex = 0
    private var loadId = 0L
    private var extensionReady = false
    private var extensionInstalled = false
    private var started = false
    private val loadTimeout = Runnable { finishLoading(loadId, false) }
    private var autoRetryIndex = 0
    private val autoRetry = Runnable {
        if (started && retry.isShown) retryLoad()
    }
    private val connectivityManager by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                if (started && retry.isShown) {
                    autoRetryIndex = 0
                    cover.removeCallbacks(autoRetry)
                    retryLoad()
                }
            }
        }
    }
    private val playerReadyListener: (Long) -> Unit = { id -> finishLoading(id, true) }
    private val playerStallListener: () -> Unit = { recoverFromStall() }
    private val demotvApp: DemotvApplication get() = application as DemotvApplication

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
        val app = demotvApp
        geckoRuntime = app.geckoRuntime
        geckoSession = GeckoSession()
        geckoSession.settings.userAgentOverride = DESKTOP_UA
        geckoSession.navigationDelegate = navigationDelegate
        geckoSession.permissionDelegate = permissionDelegate
        geckoSession.open(geckoRuntime)
        app.onPlayerReady = playerReadyListener
        app.onPlayerStall = playerStallListener
        app.ensurePlayerExtension { installed ->
            if (isDestroyed) return@ensurePlayerExtension
            extensionReady = true
            extensionInstalled = installed
            if (started) openLivePage()
        }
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
            setTextColor(getColor(R.color.text_primary))
            textSize = 20f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        retry = Button(this).apply {
            isAllCaps = false
            visibility = View.GONE
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.retry_button_background)
            setTextColor(getColor(R.color.text_primary))
            textSize = 18f
            stateListAnimator = null
            minWidth = 0
            minHeight = 0
            val padH = (32 * resources.displayMetrics.density).toInt()
            val padV = (14 * resources.displayMetrics.density).toInt()
            setPadding(padH, padV, padH, padV)
            setOnClickListener {
                autoRetryIndex = 0
                retryLoad()
            }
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
        if (touchDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            screen.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.systemGestureExclusionRects = listOf(Rect(0, 0, edgeWidthPx, v.height))
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (touchDevice) {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) touchConsumed = false
            if (touchConsumed) {
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    touchConsumed = false
                }
                return true
            }
            if (!drawer.isShown && !retry.isShown) {
                handleTouch(ev)
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun handleTouch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = ev.x
                touchDownY = ev.y
                volumeSteps = 0
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - touchDownX
                val dy = ev.y - touchDownY
                if (touchDownX <= edgeWidthPx && dx > edgeWidthPx && dx > abs(dy)) {
                    touchConsumed = true
                    openDrawer()
                } else if (abs(dy) > abs(dx)) {
                    val steps = ((touchDownY - ev.y) / volumeStepPx).toInt()
                    val delta = steps - volumeSteps
                    if (delta != 0) {
                        repeat(abs(delta)) {
                            audioManager.adjustStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                                AudioManager.FLAG_SHOW_UI,
                            )
                        }
                        volumeSteps = steps
                    }
                }
            }
        }
    }

    private fun switchChannel(index: Int) {
        if (index == channelIndex) return
        channelIndex = index
        autoRetryIndex = 0
        if (extensionReady) openLivePage()
    }

    private fun openDrawer(focusIndex: Int = channelIndex) {
        channelRows.removeAllViews()
        channels.forEachIndexed { index, channel ->
            val row = layoutInflater.inflate(R.layout.channel_row, channelRows, false)
            val current = index == channelIndex
            row.findViewById<TextView>(R.id.channel_name).text = channel.name
            row.findViewById<TextView>(R.id.channel_current_label).visibility = if (current) View.VISIBLE else View.GONE
            row.contentDescription = if (current) getString(R.string.channel_current_description, channel.name) else channel.name
            row.setOnClickListener {
                closeDrawer()
                switchChannel(index)
            }
            channelRows.addView(row)
        }
        geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        cover.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        drawer.visibility = View.VISIBLE
        drawerBack.isEnabled = true
        channelRows.getChildAt(focusIndex).requestFocus()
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
        if (!extensionInstalled) {
            showLoadFailure()
            return
        }
        val channel = channels[channelIndex]
        val channelName = channel.name
        val id = ++loadId
        currentChannel = channel
        demotvApp.beginPlayerLoad(id)
        cover.removeCallbacks(loadTimeout)
        cover.removeCallbacks(autoRetry)
        loading.text = getString(R.string.live_loading, channelName)
        retry.text = getString(R.string.live_retry, channelName)
        loading.visibility = View.VISIBLE
        retry.visibility = View.GONE
        cover.visibility = View.VISIBLE
        geckoView.isFocusable = false
        if (!drawer.isShown) cover.requestFocus()
        geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        cover.postDelayed(loadTimeout, PLAYER_TIMEOUT_MS)
        geckoSession.loadUri(channel.page.toString())
    }

    private fun retryLoad() {
        if (extensionInstalled) {
            openLivePage()
            return
        }
        loading.text = getString(R.string.live_loading, channels[channelIndex].name)
        loading.visibility = View.VISIBLE
        retry.visibility = View.GONE
        cover.visibility = View.VISIBLE
        demotvApp.ensurePlayerExtension { installed ->
            if (isDestroyed) return@ensurePlayerExtension
            extensionReady = true
            extensionInstalled = installed
            if (installed) openLivePage() else showLoadFailure()
        }
    }

    private fun recoverFromStall() {
        if (!started || cover.isShown) return
        openLivePage()
    }

    private fun showLoadFailure() {
        ++loadId
        cover.removeCallbacks(loadTimeout)
        geckoSession.loadUri("about:blank")
        loading.visibility = View.GONE
        retry.text = getString(R.string.live_retry, channels[channelIndex].name)
        retry.visibility = View.VISIBLE
        cover.visibility = View.VISIBLE
        geckoView.isFocusable = false
        if (!drawer.isShown) retry.requestFocus()
        cover.removeCallbacks(autoRetry)
        if (autoRetryIndex < AUTO_RETRY_DELAYS_MS.size) {
            cover.postDelayed(autoRetry, AUTO_RETRY_DELAYS_MS[autoRetryIndex++])
        }
    }

    private fun finishLoading(id: Long, ready: Boolean) {
        if (id != loadId) return
        if (ready) {
            ++loadId
            autoRetryIndex = 0
            cover.removeCallbacks(loadTimeout)
            cover.visibility = View.GONE
            geckoView.isFocusableInTouchMode = true
            if (!drawer.isShown) {
                geckoView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                geckoView.requestFocus()
            }
        } else {
            showLoadFailure()
        }
    }

    private fun handleRemoteKey(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                val step = if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                val next = (channelIndex + step + channels.size) % channels.size
                if (drawer.isShown) {
                    val index = channelRows.indexOfChild(channelRows.focusedChild)
                    channelRows.getChildAt((index + step + channels.size) % channels.size).requestFocus()
                } else {
                    openDrawer(next)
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
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        ) {
            if (drawer.isShown || retry.isShown) return false
            return true
        }
        return false
    }

    override fun onStart() {
        super.onStart()
        started = true
        connectivityManager.registerDefaultNetworkCallback(networkCallback)
        if (extensionReady) openLivePage()
    }

    override fun onStop() {
        started = false
        connectivityManager.unregisterNetworkCallback(networkCallback)
        cover.removeCallbacks(autoRetry)
        if (drawer.isShown) closeDrawer()
        ++loadId
        cover.removeCallbacks(loadTimeout)
        geckoSession.loadUri("about:blank")
        super.onStop()
    }

    override fun onDestroy() {
        if (demotvApp.onPlayerReady === playerReadyListener) demotvApp.onPlayerReady = null
        if (demotvApp.onPlayerStall === playerStallListener) demotvApp.onPlayerStall = null
        screen.removeView(geckoView)
        geckoView.releaseSession()
        geckoSession.close()
        super.onDestroy()
    }
}
