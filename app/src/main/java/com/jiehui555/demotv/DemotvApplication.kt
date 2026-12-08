package com.jiehui555.demotv

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

private const val EXTENSION_URI = "resource://android/assets/extensions/demotv/"
private const val EXTENSION_ID = "demotv@jiehui555"
// GeckoView 内置原生消息通道的名称固定为 browser
private const val MESSAGING_NAME = "browser"

class DemotvApplication : Application() {
    // GeckoRuntime 每个进程只允许一个，必须跨 Activity 重建复用
    val geckoRuntime: GeckoRuntime by lazy { GeckoRuntime.create(this) }

    // 原生消息端口跨 Activity 存活，首帧回调带回发起它的加载编号
    var onPlayerReady: ((Long) -> Unit)? = null
    var onPlayerStall: (() -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var playerPort: WebExtension.Port? = null
    private var expectedLoadId = 0L

    fun beginPlayerLoad(id: Long) {
        expectedLoadId = id
        playerPort?.postMessage(JSONObject().put("expect", id))
    }

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val json = message as? JSONObject ?: return
            if (json.optBoolean("stall")) {
                mainHandler.post { onPlayerStall?.invoke() }
                return
            }
            if (!json.optBoolean("ready")) return
            val id = json.optLong("expect", -1)
            if (id < 0) return
            mainHandler.post { onPlayerReady?.invoke(id) }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            if (playerPort === port) playerPort = null
        }
    }

    private val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            playerPort = port
            port.setDelegate(portDelegate)
            port.postMessage(JSONObject().put("expect", expectedLoadId))
        }
    }

    fun ensurePlayerExtension(onResult: (Boolean) -> Unit) {
        geckoRuntime.webExtensionController.ensureBuiltIn(EXTENSION_URI, EXTENSION_ID).accept(
            { extension ->
                extension?.setMessageDelegate(messageDelegate, MESSAGING_NAME)
                onResult(extension != null)
            },
            { error ->
                Log.w("demotv", "extension install failed", error)
                onResult(false)
            },
        )
    }
}
