package me.rerere.rikkahub.ui.pages.setting

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.service.scheduling.*
import me.rerere.rikkahub.ui.pages.setting.components.SettingGroupItem
import java.util.Date

private data class LegacyTaskRead(val tasks: List<UserTask> = emptyList(), val failed: Boolean = false)

/** Existing jobs only. No schedule/reconcile/resume or forget actions, no network reads. */
@Composable
internal fun LegacyScheduledTaskSetting(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val scheduler = remember(context) { TaskScheduler.get(context) }
    val state by remember(scheduler) {
        scheduler.legacyTasks().map { LegacyTaskRead(it) }.catch { emit(LegacyTaskRead(failed = true)) }
    }.collectAsStateWithLifecycle(initialValue = LegacyTaskRead())
    var open by rememberSaveable { mutableStateOf(false) }
    if (state.tasks.isNotEmpty() || state.failed) {
        SettingGroupItem(
            title = stringResource(R.string.task_scheduler_legacy_title),
            subtitle = stringResource(R.string.task_scheduler_legacy_hint),
            icon = { Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(20.dp)) },
            contentPadding = contentPadding,
            onClick = { open = true },
        )
    }
    if (!open) return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var cancelError by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text(stringResource(R.string.task_scheduler_legacy_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.task_scheduler_legacy_hint), style = MaterialTheme.typography.bodySmall)
                if (state.failed || cancelError) Text(stringResource(R.string.task_scheduler_legacy_error), color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.tasks, key = { it.id }) { task ->
                        var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val date = Date(task.due)
                                Text(DateFormat.getDateFormat(context).format(date) + " · " + DateFormat.getTimeFormat(context).format(date),
                                    style = MaterialTheme.typography.labelSmall)
                                Text(stringResource(legacyStatus(task.phase)), color = MaterialTheme.colorScheme.primary)
                                SelectionContainer { Text(task.prompt, maxLines = if (expanded) Int.MAX_VALUE else 2,
                                    overflow = TextOverflow.Ellipsis) }
                                if (expanded && task.result.isNotBlank()) SelectionContainer { Text(task.result) }
                                if (expanded && task.lastAnswer.isNotBlank() && task.lastAnswer != task.result) {
                                    Text(stringResource(R.string.task_scheduler_last_answer), style = MaterialTheme.typography.labelMedium)
                                    SelectionContainer { Text(task.lastAnswer) }
                                }
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text(stringResource(if (expanded) R.string.task_scheduler_less else R.string.task_scheduler_details))
                                }
                                if (TaskRules.cancellable(task.phase)) TextButton(enabled = !busy, onClick = {
                                    busy = true
                                    cancelError = false
                                    scope.launch {
                                        try { scheduler.cancel(task.id) }
                                        catch (e: CancellationException) { throw e }
                                        catch (_: Exception) { cancelError = true }
                                        finally { busy = false }
                                    }
                                }) { Text(stringResource(R.string.task_scheduler_legacy_cancel)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { open = false }) { Text(stringResource(R.string.task_scheduler_close)) }
        },
    )
}

private fun legacyStatus(phase: TaskPhase): Int = when (phase) {
    TaskPhase.QUEUED -> R.string.task_scheduler_status_queued
    TaskPhase.RUNNING -> R.string.task_scheduler_status_running
    TaskPhase.READY -> R.string.task_scheduler_status_ready
    TaskPhase.AWAITING_USER -> R.string.task_scheduler_status_waiting
    TaskPhase.OPENED -> R.string.task_scheduler_status_opened
    TaskPhase.FAILED -> R.string.task_scheduler_status_failed
    TaskPhase.CANCELLED -> R.string.task_scheduler_status_cancelled
    TaskPhase.PAUSED -> R.string.task_scheduler_paused
}
