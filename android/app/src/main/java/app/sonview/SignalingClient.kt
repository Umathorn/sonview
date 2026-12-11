package app.sonview

import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * WebSocket link to the SonView server. Registers this phone as a host and
 * reconnects with backoff when the network drops. Callbacks run on the main thread.
 */
class SignalingClient(
    private val url: String,
    private val deviceId: String,
    private val deviceName: String,
    private val onMessage: (JSONObject) -> Unit,
    private val onOffline: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var ws: WebSocket? = null
    private var closed = false
    private var backoffMs = 1000L

    fun connect() {
        if (closed) return
        ws = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                backoffMs = 1000L
                webSocket.send(JSONObject().put("type", "host").put("deviceId", deviceId).put("name", deviceName).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
                main.post { if (webSocket == ws) onMessage(msg) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "signaling failed: ${t.message}")
                main.post { if (webSocket == ws) retry() }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                main.post { if (webSocket == ws) retry() }
            }
        })
    }

    private fun retry() {
        ws = null
        if (closed) return
        onOffline()
        main.postDelayed({ connect() }, backoffMs)
        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
    }

    fun send(msg: JSONObject) {
        ws?.send(msg.toString())
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        ws?.close(1000, "bye")
        ws = null
    }

    companion object { private const val TAG = "SonView" }
}
