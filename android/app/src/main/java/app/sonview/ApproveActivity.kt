package app.sonview

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/**
 * "A PC wants to connect" dialog, shown over whatever app is open.
 * Closes itself when the request goes away (answered, timed out, or the PC gave up).
 */
class ApproveActivity : AppCompatActivity() {

    private var dialog: AlertDialog? = null
    private var shown: PcRequest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ShareState.flow.collect { state ->
                    val req = (state as? ShareState.Ready)?.request
                    if (req == null) finish() else if (req != shown) show(req)
                }
            }
        }
    }

    private fun show(req: PcRequest) {
        shown = req
        dialog?.let { old -> dialog = null; old.dismiss() } // Cleared first so its dismiss does not finish().
        val view = layoutInflater.inflate(R.layout.dialog_approve, null)
        view.findViewById<TextView>(R.id.message).text = getString(R.string.request_message, req.pcName)
        val trust = view.findViewById<CheckBox>(R.id.trust)
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.request_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.allow) { _, _ -> ShareService.answer(this, req.seq, allow = true, trust = trust.isChecked) }
            .setNegativeButton(R.string.deny) { _, _ -> ShareService.answer(this, req.seq, allow = false, trust = false) }
            // Back just hides the dialog; the notification can still answer.
            .setOnCancelListener { finish() }
            .create()
            .also {
                it.setCanceledOnTouchOutside(false)
                it.setOnDismissListener { if (dialog === it) finish() }
                it.show()
            }
    }

    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }

    companion object {
        fun intent(ctx: Context) = Intent(ctx, ApproveActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
