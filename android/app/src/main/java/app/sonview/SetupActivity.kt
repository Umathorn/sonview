package app.sonview

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.button.MaterialButton

/**
 * First-run guide, also reachable from the main screen: what SonView does,
 * notifications (to see connection requests), control (accessibility), and how to connect from the PC.
 * Permission steps can be skipped; each shows a tick once it is done.
 */
class SetupActivity : AppCompatActivity() {

    private class Step(
        val title: Int,
        val body: Context.() -> String,
        val action: Int? = null,
        val extra: Int? = null,
        val isDone: (Context.() -> Boolean)? = null,
    )

    private val steps = listOf(
        Step(R.string.setup1_title, { getString(R.string.setup1_body) }),
        Step(R.string.setup2_title, { getString(R.string.setup2_body) }, action = R.string.setup2_action,
            isDone = { NotificationManagerCompat.from(this).areNotificationsEnabled() }),
        Step(R.string.setup3_title, { getString(R.string.setup3_body) }, action = R.string.go_settings, extra = R.string.setup3_extra,
            isDone = { ControlService.isEnabled(this) }),
        Step(R.string.setup4_title, { getString(R.string.setup4_body, ServerUrls.web) }),
    )

    private var index = 0
    private lateinit var counter: TextView
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var done: TextView
    private lateinit var action: MaterialButton
    private lateinit var extra: MaterialButton
    private lateinit var back: MaterialButton
    private lateinit var next: MaterialButton

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) openAppNotificationSettings() // Asked before and refused: only Settings can turn it on now.
        render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        counter = findViewById(R.id.counter)
        title = findViewById(R.id.title)
        body = findViewById(R.id.body)
        done = findViewById(R.id.done)
        action = findViewById(R.id.action)
        extra = findViewById(R.id.extra)
        back = findViewById(R.id.back)
        next = findViewById(R.id.next)
        index = savedInstanceState?.getInt("step") ?: 0

        back.setOnClickListener { index--; render() }
        next.setOnClickListener {
            if (index < steps.lastIndex) { index++; render() } else finishSetup()
        }
        action.setOnClickListener {
            when (steps[index].title) {
                R.string.setup2_title -> askNotifications()
                R.string.setup3_title -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        // Android 13+ blocks the accessibility switch for apps installed from an APK file
        // until "Allow restricted settings" is chosen on the app's info page.
        extra.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        render() // Coming back from Settings.
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", index)
    }

    private fun render() {
        val step = steps[index]
        counter.text = getString(R.string.setup_counter, index + 1, steps.size)
        title.setText(step.title)
        body.text = step.body(this)
        val isDone = step.isDone?.invoke(this)
        done.visibility = if (isDone == true) View.VISIBLE else View.GONE
        action.visibility = if (step.action != null && isDone != true) View.VISIBLE else View.GONE
        step.action?.let { action.setText(it) }
        extra.visibility = if (step.extra != null && isDone != true) View.VISIBLE else View.GONE
        step.extra?.let { extra.setText(it) }
        back.visibility = if (index > 0) View.VISIBLE else View.INVISIBLE
        next.setText(when {
            index == steps.lastIndex -> R.string.setup_finish
            isDone == false -> R.string.setup_skip
            else -> R.string.setup_next
        })
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        else openAppNotificationSettings()
    }

    private fun openAppNotificationSettings() {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun finishSetup() {
        getSharedPreferences("sonview", MODE_PRIVATE).edit().putBoolean(DONE_KEY, true).apply()
        finish()
    }

    companion object {
        private const val DONE_KEY = "setupDone"
        fun isDone(ctx: Context) = ctx.getSharedPreferences("sonview", MODE_PRIVATE).getBoolean(DONE_KEY, false)
    }
}
