package com.ramagro.ai.ui.screens

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmAskDraft
import com.ramagro.ai.FarmAskDraftContract

private const val HOST_BRIDGE = "me.rerere.rikkahub.ui.activity.FarmAskHostActivity"
internal fun farmAskHostIntent(context: Context) = Intent(FarmAskDraftContract.ACTION).setClassName(context.packageName, HOST_BRIDGE)
internal fun hasFarmAskHost(context: Context): Boolean = farmAskHostIntent(context).resolveActivity(context.packageManager) != null

/** Compact question-only handoff; optional local summaries still require an exact immutable preview.
 * The editable question and optional review are part of the page-owned chat panel,
 * not a modal window. No Network/API calls or automatic tool execution happen on the farm page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FarmAskAiReview(lang: String, weather: String?, observation: String?, farms: String?, diary: String? = null, initialQuestion: String = "", pageSummary: String? = null, regionSummary: String? = null, onDismiss: () -> Unit, onOpenDraft: (String) -> Unit, onAskQuestion: ((String) -> Unit)? = null, inlineReply: Boolean = false) {
    val en = lang == "en"
    fun t(hi: String, english: String) = if (en) english else hi
    var question by remember(initialQuestion) { mutableStateOf(initialQuestion.take(FarmAskDraftContract.MAX_QUESTION_LENGTH)) }
    var useWeather by remember(weather) { mutableStateOf(false) }
    var useReport by remember(observation) { mutableStateOf(false) }
    var useFarms by remember(farms) { mutableStateOf(false) }
    var useDiary by remember(diary) { mutableStateOf(false) }
    var usePage by remember(pageSummary) { mutableStateOf(false) }
    var useRegion by remember(regionSummary) { mutableStateOf(false) }
    var showContext by remember { mutableStateOf(false) }
    // A changed/revoked location or other context invalidates the prior exact
    // preview; confirm only the currently selected content, never stale context.
    var reviewed by remember(weather, observation, farms, diary, pageSummary, regionSummary) { mutableStateOf<String?>(null) }
    val selected = listOf(weather.takeIf { useWeather }, observation.takeIf { useReport },
        farms.takeIf { useFarms }, diary.takeIf { useDiary }, pageSummary.takeIf { usePage }, regionSummary.takeIf { useRegion }).count { it != null }
    val hasContext = listOf(weather, observation, farms, diary, pageSummary, regionSummary).any { it != null }
    val questionOnly = question.trim().takeIf { it.isNotBlank() && it.length <= FarmAskDraftContract.MAX_QUESTION_LENGTH }
    val draft = if (selected > 0) FarmAskDraft.build(question, weather.takeIf { useWeather },
        observation.takeIf { useReport }, farms.takeIf { useFarms }, diary.takeIf { useDiary },
        pageSummary.takeIf { usePage }, regionSummary.takeIf { useRegion }) else questionOnly
    BackHandler(onBack = onDismiss)
    BoxWithConstraints(Modifier.fillMaxSize().testTag("farm_ai_chat_container")) {
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth()
                .heightIn(max = maxHeight * .92f).testTag("farm_ai_chat_composer"),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .7f)),
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()).testTag("farm_ai_compact_sheet"),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Chat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Ram Agro AI", modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, t("बंद करें", "Close")) }
                }
                if (reviewed == null) {
                    val dictate = rememberFarmDictation(en) { words ->
                        question = (question.trimEnd() + " " + words).trim().take(FarmAskDraftContract.MAX_QUESTION_LENGTH)
                    }
                    OutlinedTextField(question, { question = it.take(FarmAskDraftContract.MAX_QUESTION_LENGTH) },
                        trailingIcon = { TextButton(onClick = dictate) { Text(t("बोलें", "Speak")) } },
                        label = { Text(t("सवाल लिखें", "Type a question")) }, minLines = 1, maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("farm_ai_question"))
                    if (pageSummary != null && !showContext) {
                        FarmAskOption(t("इस पेज का हिसाब जोड़ें", "Include this page’s summary"),
                            true, usePage, { usePage = it }, "farm_ai_quick_page")
                    }
                    if (hasContext) {
                        TextButton(onClick = { showContext = !showContext }, modifier = Modifier.testTag("farm_ai_add_context")) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showContext) t("सारांश विकल्प छिपाएँ ($selected)", "Hide context options ($selected)")
                                else t("सारांश जोड़ें (वैकल्पिक) · $selected", "Add context (optional) · $selected"))
                        }
                    }
                    if (showContext) {
                        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (weather != null) FarmAskOption(t("सार्वजनिक नगर का मौसम", "Public-town forecast"), true, useWeather, { useWeather = it }, "farm_ai_context_weather")
                            if (observation != null) FarmAskOption(t("चुना हुआ सहेजा अवलोकन", "Selected saved observation"), true, useReport, { useReport = it }, "farm_ai_context_observation")
                            if (farms != null) FarmAskOption(t("खेतों के कुल क्षेत्रफलों का सारांश", "Aggregate saved farm areas"), true, useFarms, { useFarms = it }, "farm_ai_context_farms")
                            if (diary != null) FarmAskOption(t("डायरी की कुल संख्या और फ़सल सारांश", "Aggregate diary count and crops only"), true, useDiary, { useDiary = it }, "farm_ai_context_diary")
                            if (pageSummary != null) FarmAskOption(t("इस पेज का चुना सारांश", "This page's selected summary"), true, usePage, { usePage = it }, "farm_ai_context_page")
                            if (regionSummary != null) FarmAskOption(t("फसल सलाह के लिए सार्वजनिक नगर", "Selected public town for crop advice"), true, useRegion, { useRegion = it }, "farm_ai_context_region")
                            Text(t("फ़ोटो, निजी GPS, खेत का नाम, सीमा, API key और पूरी डायरी नहीं जोड़ी जाती।",
                                "Photos, exact GPS, farm names, boundaries, API keys and full diaries are never attached."),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(if (selected == 0) {
                        if (onAskQuestion == null) t("सिर्फ़ सवाल चैट में खुलेगा। वहाँ भेजें दबाएँ।", "Only your question will open in chat. Press Send there.")
                        else if (inlineReply) t("सिर्फ़ सवाल AI को जाएगा और जवाब इसी पेज पर खुलेगा।", "Only your question will be sent; the reply opens on this page.")
                        else t("सिर्फ़ सवाल नई AI चैट में भेजा जाएगा।", "Only your question will be sent in a new AI chat.")
                    }
                        else t("चुना सारांश भेजने से पहले पूरा पाठ देखें।", "Review the exact text before adding selected context."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        if (selected == 0) questionOnly?.let(onAskQuestion ?: onOpenDraft) else reviewed = draft
                    }, enabled = draft != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag(if (selected == 0) "farm_ai_open_draft" else "farm_ai_review")) {
                        Text(if (selected == 0 && inlineReply) t("यहीं पूछें", "Ask here")
                             else if (selected == 0) t("चैट में पूछें", "Ask in chat")
                             else t("पूरा पाठ देखें", "Review exact text"))
                    }
                } else {
                    Text(t("यही सवाल और चुना सारांश चैट ड्राफ्ट में खुलेगा। Send करने से पहले बदल सकते हैं।",
                        "Only this exact question and selected summary will open in chat. Edit before pressing Send."),
                        style = MaterialTheme.typography.bodySmall)
                    Text(reviewed.orEmpty(), modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()).testTag("farm_ai_exact_preview"),
                        style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { reviewed?.let(onOpenDraft) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("farm_ai_open_draft")) {
                        Text(t("चैट ड्राफ्ट खोलें", "Open chat draft"))
                    }
                    TextButton(onClick = { reviewed = null }) { Text(t("बदलें", "Edit")) }
                }
            }
        }
    }
}

@Composable
private fun FarmAskOption(label: String, enabled: Boolean, checked: Boolean, change: (Boolean) -> Unit, tag: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = change, enabled = enabled, modifier = Modifier.testTag(tag))
        Text(label, modifier = Modifier.weight(1f))
    }
}
