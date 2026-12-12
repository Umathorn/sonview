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
    private var approvalDialog: androidx.appcompat.app.AlertDialog? = null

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
        enableControl.setOnClickListener { showAccessibilityDisclosure() }
        findViewById<MaterialButton>(R.id.forget).setOnClickListener {
            TrustedPcs.clear(this)
            android.widget.Toast.makeText(this, R.string.forgot_pcs, android.widget.Toast.LENGTH_SHORT).show()
        }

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

    /**
     * Prominent disclosure required by Google Play before the user enables the
     * Accessibility service. It needs an explicit "Agree"; declining keeps view-only mode,
     * and the user can reopen it any time from the "allow control" button.
     */
    private fun showAccessibilityDisclosure() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclosure_title)
            .setMessage(getText(R.string.disclosure_body))
            .setCancelable(false)
            .setPositiveButton(R.string.disclosure_accept) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton(R.string.disclosure_decline, null)
            .show()
    }

    /** Ask the owner whether a computer may connect (also offered as a notification). */
    private fun showApproval(name: String?) {
        if (name == null) {
            approvalDialog?.dismiss()
            approvalDialog = null
            return
        }
        if (approvalDialog?.isShowing == true) return
        approvalDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.approve_title)
            .setMessage(getString(R.string.approve_text, name))
            .setCancelable(false)
            .setPositiveButton(R.string.approve_once) { _, _ -> ShareService.approve(this, remember = false) }
            .setNeutralButton(R.string.approve_always) { _, _ -> ShareService.approve(this, remember = true) }
            .setNegativeButton(R.string.deny) { _, _ -> ShareService.deny(this) }
            .show()
    }

    private fun render(state: ShareState) {
        val sharing = state != ShareState.Idle
        toggle.setText(if (sharing) R.string.stop else R.string.start)
        enableControl.visibility = if (sharing && !ControlService.isEnabled(this)) View.VISIBLE else View.GONE

        showApproval((state as? ShareState.Ready)?.pendingViewer)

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
