package me.rerere.rikkahub.ui.pages.chat

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import me.rerere.rikkahub.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class OwnNotice(val title: String, val body: String, val postedAt: Long, val category: String = "")
internal data class OwnNoticeSnapshot(val notifications: List<OwnNotice>?, val enabled: Boolean, val checkedAt: Long)
internal const val OWN_NOTICE_REFRESH_MS = 10_000L

private fun activeOwnNotices(context: Context): List<OwnNotice>? = runCatching {
    // The Android API only returns active notifications posted by this application/UID.
    // Never connect a NotificationListenerService, other applications, or private history.
    val manager = context.getSystemService(NotificationManager::class.java) ?: return null
    manager.activeNotifications.asSequence().filter {
        it.packageName == context.packageName && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
    }.sortedByDescending { it.postTime }.take(100).map {
        val extras = it.notification.extras
        OwnNotice(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(200),
            (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
                ?.toString().orEmpty().take(1000), it.postTime,
            manager.getNotificationChannel(it.notification.channelId)?.name?.toString().orEmpty().take(100))
    }.toList()
}.getOrNull()

/** Only polls the operating system's already-posted app notifications; no AI, network, or other apps. */
@Composable
internal fun AppNoticesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var snapshot by remember { mutableStateOf<OwnNoticeSnapshot?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var settingsFailed by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle, refresh) {
        // Cancel on pause/dismiss. Returning from Android settings refreshes immediately.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                snapshot = withContext(Dispatchers.IO) {
                    OwnNoticeSnapshot(activeOwnNotices(context),
                        NotificationManagerCompat.from(context).areNotificationsEnabled(), System.currentTimeMillis())
                }
                delay(OWN_NOTICE_REFRESH_MS)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.home_app_notices))
            }
        },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.home_app_notices_explanation), style = MaterialTheme.typography.bodySmall)
                val state = snapshot
                if (state == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    if (!state.enabled) Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                        Text(stringResource(R.string.home_app_notices_disabled), Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.home_app_notices_live), color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(state.checkedAt))
                            Text(stringResource(R.string.home_app_notices_last_checked, time),
                                style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { refresh++ }) {
                            Icon(Icons.Rounded.Refresh, stringResource(R.string.home_app_notices_refresh))
                        }
                    }
                    when {
                        state.notifications == null -> Text(stringResource(R.string.home_app_notices_error))
                        state.notifications.isEmpty() -> Surface(
                            modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.home_app_notices_empty), fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.home_app_notices_empty_hint), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        else -> {
                            Text(stringResource(R.string.home_app_notices_count, state.notifications.size), style = MaterialTheme.typography.labelLarge)
                            state.notifications.forEach { OwnNoticeCard(it) }
                        }
                    }
                }
                if (settingsFailed) Text(stringResource(R.string.device_permission_open_failed), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            TextButton(onClick = {
                settingsFailed = runCatching {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }.isFailure
            }) { Text(stringResource(R.string.home_app_notices_settings)) }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } })
}

@Composable
internal fun OwnNoticeCard(notice: OwnNotice) {
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (notice.category.isNotBlank()) Text(notice.category, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            Text(notice.title.ifBlank { stringResource(R.string.app_name) },
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (notice.body.isNotBlank()) Text(notice.body, style = MaterialTheme.typography.bodyMedium)
            Text(android.text.format.DateFormat.getDateFormat(context).format(java.util.Date(notice.postedAt)) +
                " · " + android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(notice.postedAt)),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
