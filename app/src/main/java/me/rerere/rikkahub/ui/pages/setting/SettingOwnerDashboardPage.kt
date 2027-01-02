package me.rerere.rikkahub.ui.pages.setting

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.settings.LastChatSettingGroupItem
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.pages.setting.components.SettingsGroup

@Composable
internal fun OwnerDashboardSettingsEntry(
    configuredUrl: String,
    contentPadding: PaddingValues,
    hapticsEnabled: Boolean? = null,
    onClick: () -> Unit,
) {
    val haptics = rememberPremiumHaptics(hapticsEnabled)
    SettingsGroup(title = stringResource(R.string.owner_dashboard_group)) {
        LastChatSettingGroupItem(
            darkTheme = LocalDarkMode.current,
            onHaptic = { haptics.perform(HapticPattern.Pop) },
            title = stringResource(R.string.owner_dashboard_title),
            subtitle = stringResource(
                if (OwnerDashboardPolicy.approvedUrl(configuredUrl) == null) R.string.owner_dashboard_disconnected
                else R.string.owner_dashboard_configured,
            ),
            icon = { Icon(Icons.Rounded.Shield, null, modifier = Modifier.size(20.dp)) },
            contentPadding = contentPadding,
            onClick = onClick,
        )
    }
}

/** External browser only, with no extras, credentials, farmer data, URI grants or referrer. */
internal fun ownerDashboardIntent(configuredUrl: String): Intent? =
    OwnerDashboardPolicy.approvedUrl(configuredUrl)?.let { url ->
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    }

internal fun openOwnerDashboard(context: Context, configuredUrl: String): Boolean {
    val intent = ownerDashboardIntent(configuredUrl) ?: return false
    return runCatching { context.startActivity(intent) }.isSuccess
}

@Composable
fun SettingOwnerDashboardPage() {
    val context = LocalContext.current
    val configuredUrl = BuildConfig.OWNER_DASHBOARD_URL
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.owner_dashboard_title)) },
                navigationIcon = { BackButton() },
            )
        },
    ) { padding ->
        OwnerDashboardAccessContent(
            configuredUrl = configuredUrl,
            openInBrowser = { openOwnerDashboard(context, it) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        )
    }
}

@Composable
internal fun OwnerDashboardAccessContent(
    configuredUrl: String,
    openInBrowser: (String) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val approvedUrl = OwnerDashboardPolicy.approvedUrl(configuredUrl)
    val host = OwnerDashboardPolicy.host(configuredUrl)
    var openFailed by remember(approvedUrl) { mutableStateOf(false) }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    stringResource(
                        if (approvedUrl == null) R.string.owner_dashboard_disconnected
                        else R.string.owner_dashboard_configured,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (host != null) Text(
                    stringResource(R.string.owner_dashboard_address, host),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(
                        if (approvedUrl == null) R.string.owner_dashboard_setup
                        else R.string.owner_dashboard_browser_explanation,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(stringResource(R.string.owner_dashboard_sign_in))
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = approvedUrl != null,
            onClick = { approvedUrl?.let { openFailed = !openInBrowser(it) } },
        ) { Text(stringResource(R.string.owner_dashboard_open)) }
        if (openFailed) {
            Text(stringResource(R.string.owner_dashboard_open_failed), color = MaterialTheme.colorScheme.error)
        }
        Text(
            stringResource(R.string.owner_dashboard_no_data),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ScannerDeviceAdminSection()
    }
}
