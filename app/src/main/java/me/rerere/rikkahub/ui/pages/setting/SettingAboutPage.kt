package me.rerere.rikkahub.ui.pages.setting

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Build
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.utils.AppReleaseChecker
import me.rerere.rikkahub.utils.AppReleasePolicy
import me.rerere.rikkahub.utils.AppReleaseReadiness
import org.koin.compose.koinInject
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.settings.LastChatAboutContent
import me.rerere.rikkahub.ui.components.ui.ToastType
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.theme.LocalDarkMode

@Composable
fun SettingAboutPage() {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val haptics = rememberPremiumHaptics()
    val toaster = LocalToaster.current
    val releaseChecker: AppReleaseChecker = koinInject()
    val releaseState by releaseChecker.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var exitResult by remember { mutableStateOf<Int?>(null) }
    var exitChecking by remember { mutableStateOf(false) }
    val openReleases: () -> Unit = {
        // This fork is the app's release source. Never present upstream APKs as app updates.
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,
            Uri.parse(AppReleasePolicy.RELEASE_HISTORY))) }
            .onFailure { toaster.show(message = context.getString(R.string.fh_update_open_failed), type = ToastType.Info) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.setting_page_about), modifier = Modifier.pointerInput(
                        navController, haptics,
                    ) {
                        detectTapGestures(onLongPress = {
                            haptics.perform(HapticPattern.Pop)
                            navController.navigate(Screen.Developer)
                        })
                    })
                },
                navigationIcon = { BackButton() },
            )
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            LastChatAboutContent(
                appName = stringResource(R.string.app_name),
                versionName = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                darkTheme = LocalDarkMode.current,
                platformTitle = "Android Version",
                platformSubtitle = "${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})",
                platformIcon = Icons.Rounded.Android,
                deviceSubtitle = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                deviceIcon = Icons.Rounded.PhoneAndroid,
                architectureSubtitle = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown",
                architectureIcon = Icons.Rounded.Memory,
                onSourceCode = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite"))
                        )
                    }.onFailure { toaster.show(context.getString(R.string.fh_update_open_failed), type = ToastType.Info) }
                },
                onVersionLongPress = openReleases,
                onHaptic = { haptics.perform(HapticPattern.Pop) },
            )
            OutlinedButton(
                onClick = {
                    scope.launch {
                        if (releaseChecker.checkManually() == null) {
                            toaster.show(context.getString(R.string.fh_update_throttled), type = ToastType.Info)
                        }
                    }
                },
                enabled = releaseState != AppReleaseReadiness.Checking,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Text(stringResource(R.string.fh_check_app_updates))
            }
            val status = when (releaseState) {
                AppReleaseReadiness.Idle -> R.string.fh_update_idle
                AppReleaseReadiness.Checking -> R.string.fh_update_checking
                AppReleaseReadiness.Current -> R.string.fh_update_current
                AppReleaseReadiness.NoPublicRelease -> R.string.fh_update_not_published
                AppReleaseReadiness.Unavailable -> R.string.fh_update_unavailable
                AppReleaseReadiness.Unverified -> R.string.fh_update_unverified
                is AppReleaseReadiness.Listed -> R.string.fh_update_listed
            }
            val listed = releaseState as? AppReleaseReadiness.Listed
            Text(
                text = if (listed == null) stringResource(status) else stringResource(status, listed.versionCode),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            OutlinedButton(onClick = openReleases, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text(stringResource(R.string.fh_update_release_history))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                OutlinedButton(
                    onClick = {
                        exitChecking = true
                        scope.launch {
                            try {
                                exitResult = withContext(Dispatchers.IO) {
                                    try {
                                        val now = System.currentTimeMillis()
                                        val latest = context.applicationContext
                                            .getSystemService(ActivityManager::class.java)
                                            ?.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                                            ?.firstOrNull {
                                                it.processName == context.packageName &&
                                                    now - it.timestamp in 0L..86_400_000L
                                            }
                                        when (latest?.reason) {
                                            ApplicationExitInfo.REASON_CRASH -> R.string.fh_exit_java_crash
                                            ApplicationExitInfo.REASON_CRASH_NATIVE -> R.string.fh_exit_native_crash
                                            ApplicationExitInfo.REASON_ANR -> R.string.fh_exit_anr
                                            ApplicationExitInfo.REASON_LOW_MEMORY -> R.string.fh_exit_memory
                                            ApplicationExitInfo.REASON_USER_REQUESTED -> R.string.fh_exit_user
                                            ApplicationExitInfo.REASON_SIGNALED -> R.string.fh_exit_signal
                                            null -> R.string.fh_exit_unavailable
                                            else -> R.string.fh_exit_other
                                        }
                                    } catch (_: SecurityException) {
                                        R.string.fh_exit_unavailable
                                    } catch (_: RuntimeException) {
                                        R.string.fh_exit_unavailable
                                    }
                                }
                            } finally {
                                exitChecking = false
                            }
                        }
                    },
                    enabled = !exitChecking,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(stringResource(R.string.fh_previous_exit_check))
                }
                Text(
                    stringResource(R.string.fh_previous_exit_help),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                exitResult?.let { result ->
                    Text(stringResource(result), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
                }
            }
        }
    }
}
