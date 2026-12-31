package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.isNvidiaAuto
import me.rerere.ai.provider.NvidiaModelHealth
import me.rerere.rikkahub.R
import me.rerere.rikkahub.FarmerEditionPolicy
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.liteAutomaticProvider
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.withGlobalNvidiaPower
import me.rerere.rikkahub.ui.components.ai.ReasoningPicker
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

/** A consent review is tied to the exact provider connection at the moment it opens.
 * No key, account secret or request contents are retained by the UI. */
internal data class NvidiaMediaConsentReview(
    val accountId: Uuid,
    val revision: NvidiaModelHealth.Revision,
) {
    fun isCurrent(settings: Settings): Boolean =
        settings.liteAutomaticProvider()?.let { owner ->
            owner.id == accountId && NvidiaModelHealth.matches(revision, owner)
        } == true
}

internal fun Settings.beginNvidiaMediaConsentReview(): NvidiaMediaConsentReview? =
    liteAutomaticProvider()?.let { owner ->
        NvidiaModelHealth.capture(owner)?.let { NvidiaMediaConsentReview(owner.id, it) }
    }

internal fun Settings.confirmNvidiaMediaConsent(review: NvidiaMediaConsentReview): Settings =
    if (review.isCurrent(this)) copy(nvidiaMediaAccountId = review.accountId,
        imageGenerationAutoRouting = true) else this

/** All compatible AI tasks share one Automatic NVIDIA route and one power choice. */
@Composable
fun SettingModelPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val owner = settings.liteAutomaticProvider()
    val auto = owner?.models?.firstOrNull { it.isNvidiaAuto() }
    val mediaAllowed = owner != null && settings.nvidiaMediaAccountId == owner.id
    val nav = LocalNavController.current
    var power by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf<NvidiaMediaConsentReview?>(null) }
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(if (FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_model_page_title else R.string.farmer_ai_service)) }, navigationIcon = { BackButton() }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (FarmerEditionPolicy.legacyIntegrationEnabled) {
                        Text("Automatic · NVIDIA", style = MaterialTheme.typography.titleLarge)
                        Text("Chat, titles, summaries, suggestions, helper tasks and photo OCR use the same automatic selection. Only a compatible available model is selected. Embeddings are unavailable in Lite.")
                    } else {
                        Text(stringResource(R.string.farmer_ai_automatic), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.farmer_ai_automatic_desc))
                    }
                    TextButton(onClick = { nav.navigate(Screen.SettingProvider) }) {
                        Text(stringResource(R.string.device_permission_manage_ai))
                    }
                }
            }
            if (FarmerEditionPolicy.legacyIntegrationEnabled) Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ai_power_title), style = MaterialTheme.typography.titleLarge)
                    Text("One setting for all compatible AI tasks. The selected deployment can limit or ignore reasoning controls.")
                    Button(onClick = { power = true }) { Text(stringResource(R.string.ai_power_title)) }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.farmer_ai_media_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.farmer_ai_media_desc))
                    Text(stringResource(if (mediaAllowed) R.string.farmer_ai_media_allowed else R.string.farmer_ai_media_off))
                    TextButton(enabled = owner != null, onClick = {
                        if (mediaAllowed) vm.updateSettings { it.copy(nvidiaMediaAccountId = null, imageGenerationAutoRouting = false) }
                        else consent = settings.beginNvidiaMediaConsentReview()
                    }) { Text(stringResource(if (mediaAllowed) R.string.farmer_ai_media_disable else R.string.farmer_ai_media_review)) }
                }
            }
            if (FarmerEditionPolicy.legacyIntegrationEnabled) {
                if (owner != null) NvidiaHistorySettings(owner.id)
                TechnicalToolHistorySettings()
            }
        }
    }
    if (power && FarmerEditionPolicy.legacyIntegrationEnabled) ReasoningPicker(model = auto, reasoningTokens = settings.titleThinkingBudget,
        onDismissRequest = { power = false }, onUpdateReasoningTokens = { tokens ->
            vm.updateSettings { it.withGlobalNvidiaPower(tokens) }; power = false
        })
    consent?.let { reviewed ->
        val currentReview = reviewed.isCurrent(settings)
        LaunchedEffect(reviewed, currentReview) {
            if (!currentReview) consent = null
        }
        if (currentReview) AlertDialog(onDismissRequest = { consent = null },
            title = { Text(stringResource(R.string.farmer_media_consent_title)) },
            text = { Text(stringResource(R.string.farmer_media_consent_body)) },
            confirmButton = { TextButton(onClick = {
                consent = null
                // Recheck within the ordered settings transaction, not a captured settings copy.
                vm.updateSettings { current -> current.confirmNvidiaMediaConsent(reviewed) }
            }) { Text(stringResource(R.string.farmer_media_consent_allow)) } },
            dismissButton = { TextButton(onClick = { consent = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
