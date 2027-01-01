package me.rerere.rikkahub

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import me.rerere.rikkahub.utils.LocalCrashDiagnostics
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** An external launcher can only open the app. It cannot inject trusted chat/notification/share state. */
class LauncherActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        val localized = try { com.ramagro.ai.FarmHostSetup.localizedContext(base) }
        catch (_: RuntimeException) { base }
        super.attachBaseContext(localized)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = LocalCrashDiagnostics.pending(this)
        if (report == null) { openApp(); return }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.local_crash_title)
            .setMessage(getString(R.string.local_crash_explanation) + "\n\n" + report.text)
            .setPositiveButton(R.string.local_crash_continue) { _, _ ->
                LocalCrashDiagnostics.acknowledge(this, report)
                openApp()
            }
            .setNeutralButton(R.string.local_crash_copy, null)
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val copied = runCatching {
                    getSystemService(ClipboardManager::class.java)?.let {
                        it.setPrimaryClip(ClipData.newPlainText("Ram Agro AI diagnostics", report.text)); true
                    } ?: false
                }.getOrDefault(false)
                Toast.makeText(this, if (copied) R.string.local_crash_copied else R.string.local_crash_copy_failed, Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }
    private fun openApp() {
        startActivity(cleanMainLaunchIntent(this))
        finish()
    }
}

/** No incoming Intent is accepted: extras, URI, ClipData and grant flags cannot cross this boundary. */
internal fun cleanMainLaunchIntent(context: Context): Intent =
    Intent(context, RouteActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
