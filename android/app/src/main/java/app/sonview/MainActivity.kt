package app.sonview

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/** One screen, one button: start sharing and show the pairing code. */
class MainActivity : AppCompatActivity() {

    private lateinit var hint: TextView
    private lateinit var code: TextView
    private lateinit var toggle: MaterialButton
    private lateinit var enableControl: MaterialButton

    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) ShareService.start(this, r.resultCode, data)
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        askForScreen() // Sharing works either way; the notification just shows the code.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        hint = findViewById(R.id.hint)
        code = findViewById(R.id.code)
        toggle = findViewById(R.id.toggle)
        enableControl = findViewById(R.id.enableControl)

        toggle.setOnClickListener {
            if (ShareState.flow.value == ShareState.Idle) start() else ShareService.stop(this)
        }
        enableControl.setOnClickListener { explainControl() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ShareState.flow.collect(::render)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render(ShareState.flow.value) // Accessibility may have just been turned on.
    }

    private fun start() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            askForScreen()
        }
    }

    private fun askForScreen() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection.launch(mpm.createScreenCaptureIntent())
    }

    private fun explainControl() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.control_dialog_title)
            .setMessage(R.string.control_dialog_msg)
            .setPositiveButton(R.string.go_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun render(state: ShareState) {
        val sharing = state != ShareState.Idle
        toggle.setText(if (sharing) R.string.stop else R.string.start)
        enableControl.visibility = if (sharing && !ControlService.isEnabled(this)) View.VISIBLE else View.GONE

        when (state) {
            ShareState.Idle -> { hint.setText(R.string.idle_hint); code.visibility = View.GONE }
            ShareState.Connecting -> { hint.setText(R.string.connecting); code.visibility = View.GONE }
            ShareState.Offline -> { hint.setText(R.string.offline); code.visibility = View.GONE }
            is ShareState.Ready -> {
                hint.setText(if (state.viewerConnected) R.string.viewer_connected else R.string.code_hint)
                code.text = state.code.chunked(3).joinToString(" ")
                code.visibility = View.VISIBLE
            }
        }
    }
}
