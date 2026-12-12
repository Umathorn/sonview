package app.sonview

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the UI shows. Written by [ShareService], read by [MainActivity]. */
sealed interface ShareState {
    data object Idle : ShareState
    data object Connecting : ShareState
    data class Ready(
        val code: String,
        val viewerConnected: Boolean = false,
        /** Name of a computer waiting for the user to allow it, or null. */
        val pendingViewer: String? = null,
    ) : ShareState
    data object Offline : ShareState

    companion object {
        private val _flow = MutableStateFlow<ShareState>(Idle)
        val flow: StateFlow<ShareState> = _flow
        fun set(s: ShareState) { _flow.value = s }
    }
}
