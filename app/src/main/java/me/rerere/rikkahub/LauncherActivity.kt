package me.rerere.rikkahub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** An external launcher can only open the app. It cannot inject trusted chat/notification/share state. */
class LauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(cleanMainLaunchIntent(this))
        finish()
    }
}

/** No incoming Intent is accepted: extras, URI, ClipData and grant flags cannot cross this boundary. */
internal fun cleanMainLaunchIntent(context: Context): Intent =
    Intent(context, RouteActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
