package app.sonview

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the UI shows. Written by [ShareService], read by [MainActivity] and [ApproveActivity]. */
sealed interface ShareState {
    data object Idle : ShareState
    data object Connecting : ShareState

    /**
     * Sharing and reachable by [code]. [viewer] is the name of the connected PC, if any;
     * [request] is a PC waiting for the user to allow or refuse it.
     */
    data class Ready(val code: String, val viewer: String? = null, val request: PcRequest? = null) : ShareState
    data object Offline : ShareState

    companion object {
        private val _flow = MutableStateFlow<ShareState>(Idle)
        val flow: StateFlow<ShareState> = _flow
        fun set(s: ShareState) { _flow.value = s }
    }
}

/** A PC asking to connect. [seq] tells one request from the next, so a stale answer is ignored. */
data class PcRequest(val seq: Int, val pcId: String, val pcName: String)
