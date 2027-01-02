package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.weather.WeatherBackgroundState

internal fun WeatherBackgroundState.statusResource(): Int = when (this) {
    WeatherBackgroundState.Off -> R.string.wx_bg_off
    WeatherBackgroundState.NoPublicTown -> R.string.wx_bg_no_town
    WeatherBackgroundState.Pending -> R.string.wx_bg_pending
    WeatherBackgroundState.Enabled -> R.string.wx_bg_enabled
    WeatherBackgroundState.SchedulerUnavailable -> R.string.wx_bg_scheduler_unavailable
    WeatherBackgroundState.ConsentSaveFailed -> R.string.wx_bg_save_failed
}

internal fun weatherBackgroundCanEnable(
    state: WeatherBackgroundState, hasPublicTown: Boolean, reviewCurrent: Boolean, busy: Boolean,
): Boolean = hasPublicTown && reviewCurrent && !busy && state in setOf(
    WeatherBackgroundState.Off, WeatherBackgroundState.SchedulerUnavailable,
    WeatherBackgroundState.ConsentSaveFailed,
)

internal fun weatherBackgroundCanStop(state: WeatherBackgroundState, busy: Boolean): Boolean =
    !busy && state in setOf(WeatherBackgroundState.Enabled, WeatherBackgroundState.Pending,
        WeatherBackgroundState.SchedulerUnavailable, WeatherBackgroundState.ConsentSaveFailed)

/** An inline status opens a deliberate settings panel; no action is taken simply by opening Weather. */
@Composable internal fun WeatherBackgroundSettingsLink(state: WeatherBackgroundState, onOpen: () -> Unit) {
    WxCard(Modifier.fillMaxWidth().testTag("weather_background_settings_link"), onClick = onOpen) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.wx_bg_title), color = ink,
                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            Hint(stringResource(state.statusResource()))
        }
    }
}

/** Actual panel body shared with Compose tests: action callbacks never alter the displayed
 * state; only the real server/worker registration result supplied by the caller can do so. */
@Composable internal fun WeatherBackgroundSettingsContent(
    state: WeatherBackgroundState,
    reviewedPlaceLabel: String?,
    hasPublicTown: Boolean,
    reviewCurrent: Boolean,
    busy: Boolean,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onChoosePublicTown: () -> Unit,
    alertControls: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().testTag("weather_background_consent_content"),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(state.statusResource()), modifier = Modifier.testTag("weather_background_real_state"),
            color = when (state) {
                WeatherBackgroundState.ConsentSaveFailed, WeatherBackgroundState.SchedulerUnavailable ->
                    MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            }, fontWeight = FontWeight.SemiBold)
        if (reviewedPlaceLabel != null) Text(stringResource(R.string.wx_bg_review_town, reviewedPlaceLabel),
            style = MaterialTheme.typography.bodyMedium)
        if (!reviewCurrent) Text(stringResource(R.string.wx_bg_review_changed),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.wx_bg_disclosure), style = MaterialTheme.typography.bodySmall)
        if (!hasPublicTown || state == WeatherBackgroundState.NoPublicTown) {
            OutlinedButton(onClick = onChoosePublicTown, enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("weather_background_choose_public_town")) {
                Text(stringResource(R.string.wx_bg_choose_public))
            }
        }
        Text(stringResource(R.string.wx_bg_delivery_note), style = MaterialTheme.typography.bodySmall)
        if (busy || state == WeatherBackgroundState.Pending) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state != WeatherBackgroundState.Enabled && state != WeatherBackgroundState.Pending &&
            hasPublicTown && state != WeatherBackgroundState.NoPublicTown) {
            Button(onClick = onEnable,
                enabled = weatherBackgroundCanEnable(state, hasPublicTown, reviewCurrent, busy),
                modifier = Modifier.fillMaxWidth().testTag("weather_background_enable")) {
                Text(stringResource(if (state == WeatherBackgroundState.Off) R.string.wx_bg_enable
                    else R.string.wx_bg_retry))
            }
        }
        if (state !in setOf(WeatherBackgroundState.Off, WeatherBackgroundState.NoPublicTown)) {
            OutlinedButton(onClick = onDisable, enabled = weatherBackgroundCanStop(state, busy),
                modifier = Modifier.fillMaxWidth().testTag("weather_background_disable")) {
                Text(stringResource(R.string.wx_bg_disable))
            }
        }
        HorizontalDivider()
        Text(stringResource(R.string.wx_bg_alerts_separate), style = MaterialTheme.typography.bodySmall)
        // Category control owns separate alert consent; no notification permission is
        // requested by the forecast panel, and forecasts can work with alerts off.
        if (state == WeatherBackgroundState.Enabled && reviewCurrent) alertControls()
    }
}

@Composable internal fun WeatherBackgroundSettingsDialog(
    state: WeatherBackgroundState, reviewedPlaceLabel: String?, hasPublicTown: Boolean,
    reviewCurrent: Boolean, busy: Boolean, onEnable: () -> Unit, onDisable: () -> Unit,
    onChoosePublicTown: () -> Unit, onClose: () -> Unit,
    alertControls: @Composable () -> Unit = {},
) {
    AlertDialog(onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.wx_bg_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                WeatherBackgroundSettingsContent(state, reviewedPlaceLabel, hasPublicTown, reviewCurrent,
                    busy, onEnable, onDisable, onChoosePublicTown, alertControls)
            }
        },
        confirmButton = { TextButton(onClick = onClose, enabled = !busy) { Text(stringResource(R.string.wx_bg_close)) } })
}
