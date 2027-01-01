package me.rerere.rikkahub.ui.components.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.rememberAppLifecycleState
import me.rerere.rikkahub.utils.AppReleaseChecker
import me.rerere.rikkahub.utils.AppReleaseReadiness
import org.koin.compose.koinInject

/** Visible, completed onboarding only; no worker, install permission, or modal. */
@Composable
internal fun AppReleaseForegroundEffect(settingsReady: Boolean, optedIn: Boolean) {
    val context = LocalContext.current
    val lifecycleState by rememberAppLifecycleState()
    val toaster = LocalToaster.current
    // Default-off means no service/repository lookup on a normal fresh launch.
    if (!settingsReady || !optedIn || lifecycleState != Lifecycle.State.RESUMED) return
    val checker: AppReleaseChecker = koinInject()
    LaunchedEffect(checker) {
        if (checker.checkAutomatically(optedIn = true) is AppReleaseReadiness.Listed) {
            toaster.show(context.getString(R.string.fh_update_new_notice), type = ToastType.Info)
        }
    }
}
