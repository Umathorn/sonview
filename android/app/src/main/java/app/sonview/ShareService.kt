package app.sonview

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.projection.MediaProjection
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.UUID

/**
 * Foreground service that owns the whole sharing session: the screen capture,
 * the connection to the server, and the WebRTC link to the current viewer.
 *
 * Android allows one screen-capture permission per session, so capture starts once
 * here and the same video track is reused for every viewer who connects.
 */
class ShareService : Service() {

    private var signaling: SignalingClient? = null
    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var peer: PeerSession? = null
    private var iceServers = JSONArray()
    private var code: String? = null
    private var pending: Pair<String, String>? = null // (viewerId, viewerName) awaiting approval
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val autoDeny = Runnable { deny() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_APPROVE, ACTION_DENY -> {
                if (capturer == null) { stopSelf(); return START_NOT_STICKY } // stale tap after sharing ended
                if (intent!!.action == ACTION_APPROVE) approve(intent.getBooleanExtra(EXTRA_REMEMBER, false)) else deny()
                return START_NOT_STICKY
            }
        }
        val permission = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_PERMISSION, Intent::class.java) }
        if (permission == null || capturer != null) return START_NOT_STICKY

        // Must be foreground with the mediaProjection type before capture starts.
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(getString(R.string.connecting)),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0,
        )
        ShareState.set(ShareState.Connecting)

        try {
            startCapture(permission)
        } catch (e: Exception) {
            Log.e(TAG, "capture failed", e)
            stopSelf()
            return START_NOT_STICKY
        }

        signaling = SignalingClient(
            url = BuildConfig.SERVER_URL,
            deviceId = deviceId(),
            deviceName = Build.MODEL,
            onMessage = ::onServerMessage,
            onOffline = {
                clearPending()
                closePeer()
                ShareState.set(ShareState.Offline)
                updateNotification(getString(R.string.offline))
            },
        ).also { it.connect() }
        return START_NOT_STICKY
    }

    private fun startCapture(permission: Intent) {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions())
        val egl = EglBase.create().also { eglBase = it }
        val f = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
            .also { factory = it }

        val cap = ScreenCapturerAndroid(permission, object : MediaProjection.Callback() {
            // The user tapped "stop sharing" in the system UI.
            override fun onStop() { stopSelf() }
        }).also { capturer = it }

        val src = f.createVideoSource(true).also { source = it }
        textureHelper = SurfaceTextureHelper.create("SonViewCapture", egl.eglBaseContext)
        cap.initialize(textureHelper, this, src.capturerObserver)
        val (w, h) = captureSize()
        cap.startCapture(w, h, FPS)
        track = f.createVideoTrack("screen", src)
    }

    /** Screen size scaled so the long side is at most [MAX_SIDE] pixels, rounded to even numbers. */
    private fun captureSize(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val (w, h) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }
                .let { it.widthPixels to it.heightPixels }
        }
        val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(w, h))
        return ((w * scale).toInt() and 1.inv()) to ((h * scale).toInt() and 1.inv())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotation: resize the capture so the picture is not squashed.
        val (w, h) = captureSize()
        capturer?.changeCaptureFormat(w, h, FPS)
    }

    private fun onServerMessage(msg: JSONObject) {
        when (msg.optString("type")) {
            "hosted" -> {
                code = msg.getString("code")
                iceServers = msg.optJSONArray("iceServers") ?: JSONArray()
                ShareState.set(ShareState.Ready(code!!))
                updateNotification(getString(R.string.notif_code, code))
            }
            "viewer-joined" -> {
                closePeer()
                val id = msg.optString("viewerId")
                val name = msg.optString("viewerName").ifEmpty { "PC" }
                if (TrustedPcs.contains(this, id)) {
                    startPeer()
                } else {
                    // Never share without the phone owner's OK.
                    pending = id to name
                    ShareState.set(ShareState.Ready(code.orEmpty(), pendingViewer = name))
                    showApprovalNotification(name)
                    main.postDelayed(autoDeny, APPROVAL_TIMEOUT_MS)
                }
            }
            "signal" -> msg.optJSONObject("data")?.let { peer?.onSignal(it) }
            "viewer-left" -> { clearPending(); closePeer(); showReady() }
        }
    }

    private fun approve(remember: Boolean) {
        val (id, _) = pending ?: return
        if (remember) TrustedPcs.add(this, id)
        clearPending()
        startPeer()
    }

    private fun deny() {
        if (pending == null) return
        clearPending()
        signaling?.send(JSONObject().put("type", "deny"))
        showReady()
    }

    private fun clearPending() {
        pending = null
        main.removeCallbacks(autoDeny)
        getSystemService(NotificationManager::class.java).cancel(APPROVE_NOTIF_ID)
    }

    private fun startPeer() {
        val f = factory ?: return
        val t = track ?: return
        peer = PeerSession(
            factory = f, videoTrack = t, iceServers = iceServers,
            sendSignal = { data -> signaling?.send(JSONObject().put("type", "signal").put("data", data)) },
            onInput = { m -> ControlService.instance?.handle(m) },
            onFailed = { closePeer(); showReady() },
        )
        ShareState.set(ShareState.Ready(code.orEmpty(), viewerConnected = true))
        updateNotification(getString(R.string.viewer_connected))
    }

    private fun showApprovalNotification(name: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(APPROVE_CHANNEL, getString(R.string.approve_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        fun action(req: Int, act: String, remember: Boolean = false) = PendingIntent.getService(
            this, req, Intent(this, ShareService::class.java).setAction(act).putExtra(EXTRA_REMEMBER, remember),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, APPROVE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.approve_title))
            .setContentText(getString(R.string.approve_text, name))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(APPROVAL_TIMEOUT_MS)
            .addAction(0, getString(R.string.approve_once), action(2, ACTION_APPROVE))
            .addAction(0, getString(R.string.approve_always), action(3, ACTION_APPROVE, remember = true))
            .addAction(0, getString(R.string.deny), action(4, ACTION_DENY))
            .build()
        nm.notify(APPROVE_NOTIF_ID, n)
    }

    private fun showReady() {
        code?.let {
            ShareState.set(ShareState.Ready(it))
            updateNotification(getString(R.string.notif_code, it))
        }
    }

    private fun closePeer() {
        peer?.close()
        peer = null
    }

    override fun onDestroy() {
        clearPending()
        closePeer()
        signaling?.close()
        runCatching { capturer?.stopCapture() }
        capturer?.dispose()
        track?.dispose()
        source?.dispose()
        textureHelper?.dispose()
        factory?.dispose()
        eglBase?.release()
        ShareState.set(ShareState.Idle)
        super.onDestroy()
    }

    // ---- helpers ----

    private fun deviceId(): String {
        val prefs = getSharedPreferences("sonview", Context.MODE_PRIVATE)
        return prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("deviceId", it).apply()
        }
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text))
    }

    companion object {
        private const val TAG = "SonView"
        private const val CHANNEL = "share"
        private const val NOTIF_ID = 1
        private const val FPS = 30
        private const val MAX_SIDE = 1280
        private const val EXTRA_PERMISSION = "permission"
        private const val ACTION_STOP = "app.sonview.STOP"
        private const val ACTION_APPROVE = "app.sonview.APPROVE"
        private const val ACTION_DENY = "app.sonview.DENY"
        private const val EXTRA_REMEMBER = "remember"
        private const val APPROVE_CHANNEL = "approve"
        private const val APPROVE_NOTIF_ID = 2
        private const val APPROVAL_TIMEOUT_MS = 60_000L

        /** Called from the in-app dialog. */
        fun approve(ctx: Context, remember: Boolean) {
            ctx.startService(Intent(ctx, ShareService::class.java).setAction(ACTION_APPROVE).putExtra(EXTRA_REMEMBER, remember))
        }

        fun deny(ctx: Context) {
            ctx.startService(Intent(ctx, ShareService::class.java).setAction(ACTION_DENY))
        }

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            check(resultCode == Activity.RESULT_OK)
            val i = Intent(ctx, ShareService::class.java).putExtra(EXTRA_PERMISSION, data)
            androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, ShareService::class.java).setAction(ACTION_STOP))
        }
    }
}
