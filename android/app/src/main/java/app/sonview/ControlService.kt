package app.sonview

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject

/**
 * Turns input messages from the browser into real touches and keys on the phone.
 * Coordinates arrive as 0..1 of the screen. Only acts while sharing is running.
 */
class ControlService : AccessibilityService() {

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun handle(msg: JSONObject) {
        when (msg.optString("t")) {
            "tap" -> stroke(point(msg, "x", "y"), point(msg, "x", "y"), 50)
            "long" -> stroke(point(msg, "x", "y"), point(msg, "x", "y"), 700)
            "swipe" -> stroke(point(msg, "x1", "y1"), point(msg, "x2", "y2"), msg.optLong("ms", 300).coerceIn(50, 2000))
            "key" -> key(msg.optString("k"))
            "text" -> typeText(msg.optString("s"))
        }
    }

    private fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    private fun point(msg: JSONObject, kx: String, ky: String): Pair<Float, Float> {
        val (w, h) = screenSize()
        val x = msg.optDouble(kx, 0.5).coerceIn(0.0, 1.0) * (w - 1)
        val y = msg.optDouble(ky, 0.5).coerceIn(0.0, 1.0) * (h - 1)
        return x.toFloat() to y.toFloat()
    }

    private fun stroke(from: Pair<Float, Float>, to: Pair<Float, Float>, ms: Long) {
        val path = Path().apply { moveTo(from.first, from.second); lineTo(to.first, to.second) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun key(k: String) {
        when (k) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "backspace" -> editFocused { it.dropLast(1) }
            "enter" -> {
                val node = focusedInput() ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                } else {
                    editFocused { "$it\n" }
                }
            }
        }
    }

    private fun typeText(s: String) {
        if (s.isNotEmpty()) editFocused { it + s }
    }

    private fun focusedInput(): AccessibilityNodeInfo? =
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }

    /** Replaces the focused field's text. Hint text is ignored so typing does not append to it. */
    private fun editFocused(change: (String) -> String) {
        val node = focusedInput() ?: return
        val current = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val next = change(current)
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
        })
    }

    companion object {
        @Volatile var instance: ControlService? = null
            private set

        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, ControlService::class.java).flattenToString()
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return enabled.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
