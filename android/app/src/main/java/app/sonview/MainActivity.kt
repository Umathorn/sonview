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

/** One screen, one big button: start sharing and show the pairing code. */
class MainActivity : AppCompatActivity() {

    private lateinit var hint: TextView
    private lateinit var code: TextView
    private lateinit var toggle: MaterialButton
    private lateinit var enableControl: MaterialButton
    private lateinit var trusted: MaterialButton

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
        trusted = findViewById(R.id.trusted)

        if (!SetupActivity.isDone(this)) startActivity(Intent(this, SetupActivity::class.java))

        toggle.setOnClickListener {
            if (ShareState.flow.value == ShareState.Idle) start() else ShareService.stop(this)
        }
        enableControl.setOnClickListener { explainControl() }
        trusted.setOnClickListener { showTrusted() }
        findViewById<MaterialButton>(R.id.setup).setOnClickListener { startActivity(Intent(this, SetupActivity::class.java)) }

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

    /** Remembered PCs: tap one to forget it. */
    private fun showTrusted() {
        val pcs = TrustedPcs.all(this)
        val b = MaterialAlertDialogBuilder(this).setTitle(R.string.trusted_title)
        if (pcs.isEmpty()) {
            b.setMessage(R.string.trusted_empty).setPositiveButton(R.string.ok, null).show()
            return
        }
        b.setItems(pcs.map { it.second }.toTypedArray()) { _, i ->
            val (id, name) = pcs[i]
            MaterialAlertDialogBuilder(this)
                .setMessage(getString(R.string.forget_one, name))
                .setPositiveButton(R.string.forget) { _, _ -> TrustedPcs.remove(this, id); render(ShareState.flow.value) }
                .setNegativeButton(R.string.cancel_short, null)
                .show()
        }
            .setNeutralButton(R.string.forget_all) { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.forget_all_confirm)
                    .setPositiveButton(R.string.forget) { _, _ -> TrustedPcs.clear(this); render(ShareState.flow.value) }
                    .setNegativeButton(R.string.cancel_short, null)
                    .show()
            }
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private var shownRequest: PcRequest? = null

    private fun render(state: ShareState) {
        // A PC is waiting and the user opened the app: ask right here.
        val req = (state as? ShareState.Ready)?.request
        if (req == null) {
            shownRequest = null
        } else if (req != shownRequest && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            shownRequest = req
            startActivity(ApproveActivity.intent(this))
        }
        trusted.text = getString(R.string.trusted_button, TrustedPcs.all(this).size)
        val sharing = state != ShareState.Idle
        toggle.setText(if (sharing) R.string.stop else R.string.start)
        enableControl.visibility = if (sharing && !ControlService.isEnabled(this)) View.VISIBLE else View.GONE

        when (state) {
            ShareState.Idle -> { hint.setText(R.string.idle_hint); code.visibility = View.GONE }
            ShareState.Connecting -> { hint.setText(R.string.connecting); code.visibility = View.GONE }
            ShareState.Offline -> { hint.setText(R.string.offline); code.visibility = View.GONE }
            is ShareState.Ready -> {
                hint.text = when {
                    state.request != null -> getString(R.string.request_title, state.request.pcName)
                    state.viewer != null -> getString(R.string.viewer_connected, state.viewer)
                    else -> getString(R.string.code_hint, ServerUrls.web)
                }
                code.text = state.code.chunked(3).joinToString(" ")
                code.visibility = View.VISIBLE
            }
        }
    }
}
