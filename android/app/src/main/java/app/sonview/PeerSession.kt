package app.sonview

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack

/**
 * One WebRTC connection to one viewer. The phone is the offerer: it sends the screen
 * track and opens the "input" data channel that the browser uses for touches and keys.
 * All callbacks are delivered on the main thread.
 */
class PeerSession(
    factory: PeerConnectionFactory,
    videoTrack: VideoTrack,
    iceServers: JSONArray,
    private val sendSignal: (JSONObject) -> Unit,
    private val onInput: (JSONObject) -> Unit,
    private val onFailed: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val pc: PeerConnection
    private val input: DataChannel
    private var closed = false

    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) {
            main.post {
                if (!closed) sendSignal(JSONObject().put("candidate", JSONObject()
                    .put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex)))
            }
        }

        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            Log.i(TAG, "peer state $state")
            if (state == PeerConnection.PeerConnectionState.FAILED) main.post { if (!closed) onFailed() }
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
    }

    init {
        val config = PeerConnection.RTCConfiguration(parseIceServers(iceServers)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        pc = factory.createPeerConnection(config, observer)
            ?: error("could not create PeerConnection")

        val sender = pc.addTrack(videoTrack, listOf("screen"))
        sender.parameters = sender.parameters.apply {
            encodings.forEach { it.maxBitrateBps = 6_000_000 }
        }

        input = pc.createDataChannel("input", DataChannel.Init().apply { ordered = true })
        input.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                val msg = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return
                main.post { if (!closed) onInput(msg) }
            }
        })

        pc.createOffer(object : SdpAdapter() {
            override fun onCreateSuccess(sdp: SessionDescription) {
                pc.setLocalDescription(SdpAdapter(), sdp)
                sendSignal(JSONObject().put("sdp", JSONObject().put("type", "offer").put("sdp", sdp.description)))
            }
        }, MediaConstraints())
    }

    /** A "signal" payload from the browser: an answer or an ICE candidate. */
    fun onSignal(data: JSONObject) {
        if (closed) return
        data.optJSONObject("sdp")?.let { sdp ->
            if (sdp.optString("type") == "answer") {
                pc.setRemoteDescription(SdpAdapter(), SessionDescription(SessionDescription.Type.ANSWER, sdp.getString("sdp")))
            }
        }
        data.optJSONObject("candidate")?.let { c ->
            val candidate = c.optString("candidate")
            if (candidate.isNotEmpty()) {
                pc.addIceCandidate(IceCandidate(c.optString("sdpMid"), c.optInt("sdpMLineIndex"), candidate))
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        input.unregisterObserver()
        input.dispose()
        pc.dispose()
    }

    private open class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) { Log.w(TAG, "sdp create failed: $error") }
        override fun onSetFailure(error: String?) { Log.w(TAG, "sdp set failed: $error") }
    }

    companion object {
        private const val TAG = "SonView"

        /** Converts the server's iceServers JSON (browser format) to WebRTC objects. */
        fun parseIceServers(arr: JSONArray): List<PeerConnection.IceServer> = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val urls = o.opt("urls").let { u ->
                if (u is JSONArray) (0 until u.length()).map { u.getString(it) } else listOf(u.toString())
            }
            PeerConnection.IceServer.builder(urls)
                .setUsername(o.optString("username", ""))
                .setPassword(o.optString("credential", ""))
                .createIceServer()
        }
    }
}
