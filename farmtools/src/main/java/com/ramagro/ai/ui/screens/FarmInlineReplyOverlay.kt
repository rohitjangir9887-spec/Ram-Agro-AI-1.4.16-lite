package com.ramagro.ai.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramagro.ai.FarmAskDraftContract
import com.ramagro.ai.FarmInlinePhase
import com.ramagro.ai.FarmInlineReplyController
import com.ramagro.ai.FarmInlineReplyState
import com.ramagro.ai.farmBubblePosition
import kotlin.math.roundToInt

/**
 * Real in-layout overlay, not a Dialog, Popup, WindowManager overlay, or translucent Activity.
 * Parent fills the safe screen content area; only the measured panel/bubble intercepts touch.
 */
@Composable
fun FarmInlineReplyOverlay(
    controller: FarmInlineReplyController,
    lang: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by controller.state.collectAsStateWithLifecycle()
    fun failedLaunch() {
        android.widget.Toast.makeText(context,
            if (lang == "en") "AI chat could not open. Please retry." else "AI चैट नहीं खुली। फिर प्रयास करें।",
            android.widget.Toast.LENGTH_LONG).show()
    }
    FarmInlineReplySurface(state, lang, modifier,
        onReveal = { controller.reveal() }, onHide = controller::hide,
        onStop = controller::stop, onClose = controller::close,
        onFullChat = { if (!controller.openFullChat(context)) failedLaunch() },
        onOpenDraft = { if (!controller.openUnsentDraft(context)) failedLaunch() })
}

/** Canonical Weather footer expands in place into an editable chat. Only explicit question send is allowed.
 * In particular, no GPS, weather selection, photos, records or private data are attached. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FarmInlineWeatherAskDock(
    controller: FarmInlineReplyController,
    lang: String,
    modifier: Modifier = Modifier,
    forecastText: String? = null,
) {
    if (!controller.available) return
    val state by controller.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val en = lang == "en"
    fun t(hi: String, english: String) = if (en) english else hi
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val green = if (dark) Color(0xFF99E77F) else Color(0xFF357638)
    val surface = if (dark) Color(0xFF1F1F1F) else Color(0xFFF6F6F6)
    var editing by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    if (!editing || state.active) Surface(
        onClick = {
            if (!controller.reveal()) editing = true
        },
        color = surface,
        contentColor = if (dark) Color(0xFFFCFCFC) else Color(0xFF252525),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, green.copy(alpha = .8f)),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .heightIn(min = 56.dp).testTag("farm_page_ask_ai_weather"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Eco, null, tint = green)
            Text(t("मौसम के बारे में पूछें…", "Ask about weather…"),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Rounded.Add, null, tint = green)
        }
    }
    if (editing && !state.active) {
        // Same in-place editable chat. No modal/form window or implicit send.
        BackHandler { editing = false }
        Surface(modifier = modifier.fillMaxWidth().imePadding().padding(8.dp)
            .testTag("farm_weather_chat_composer"),
            shape = RoundedCornerShape(24.dp), color = surface,
            border = BorderStroke(1.dp, green.copy(alpha = .8f))) {
            Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(16.dp)
                .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ram Agro AI", fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleLarge)
                val dictate = rememberFarmDictation(en) { words ->
                    question = (question.trimEnd() + " " + words).trim().take(FarmAskDraftContract.MAX_QUESTION_LENGTH)
                }
                OutlinedTextField(question, { question = it.take(FarmAskDraftContract.MAX_QUESTION_LENGTH) },
                    trailingIcon = { TextButton(onClick = dictate) { Text(t("बोलें", "Speak")) } },
                    label = { Text(t("सवाल लिखें", "Type a question")) },
                    modifier = Modifier.fillMaxWidth().testTag("farm_weather_inline_question"),
                    minLines = 2, maxLines = 4)
                if (forecastText != null && !question.contains(forecastText)) {
                    TextButton(onClick = { question = (question + " " + forecastText).trim() },
                        enabled = question.length + forecastText.length + 1 <= FarmAskDraftContract.MAX_QUESTION_LENGTH) {
                        Text(t("मौसम के आँकड़े जोड़ें", "Add forecast details"))
                    }
                }
                Text(t("केवल आपका लिखा सवाल भेजा जाएगा। निजी स्थान या रिकॉर्ड नहीं जुड़ेंगे।",
                    "Only the question you type is sent. No private location or records are attached."),
                    style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = {
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            controller.submit(question)) {
                            question = ""
                            editing = false
                        }
                    },
                    enabled = FarmAskDraftContract.validQuestion(question.trim()),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("farm_weather_inline_send"),
                ) { Text(t("यहीं पूछें", "Ask here")) }
                TextButton(onClick = { editing = false }) { Text(t("बंद करें", "Close")) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FarmInlineReplySurface(
    state: FarmInlineReplyState,
    lang: String,
    modifier: Modifier = Modifier,
    onReveal: () -> Unit,
    onHide: () -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
    onFullChat: () -> Unit,
    onOpenDraft: () -> Unit,
) {
    if (!state.active) return
    val en = lang == "en"
    fun t(hi: String, english: String) = if (en) english else hi
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val green = if (dark) Color(0xFF99E77F) else Color(0xFF357638)
    val panel = if (dark) Color(0xFF1F1F1F) else Color(0xFFF9F9F9)
    val fg = if (dark) Color(0xFFFCFCFC) else Color(0xFF252525)
    val muted = if (dark) Color(0xFFB8B8B8) else Color(0xFF555555)
    var x by rememberSaveable { mutableStateOf(1f) }
    var y by rememberSaveable { mutableStateOf(.76f) }
    var tall by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    val dragThreshold = with(density) { 34.dp.toPx() }
    BackHandler(enabled = !state.collapsed, onBack = onHide)

    BoxWithConstraints(modifier.fillMaxSize()) {
        if (state.collapsed) {
            val bubbleSize = 56.dp
            val margin = 8.dp
            val roomX = with(density) { (maxWidth - bubbleSize - margin * 2).coerceAtLeast(0.dp).toPx() }
            val roomY = with(density) { (maxHeight - bubbleSize - margin * 2).coerceAtLeast(0.dp).toPx() }
            val insetPx = with(density) { margin.toPx().roundToInt() }
            val label = when {
                state.unread -> t("Ram Agro AI — नया जवाब देखें", "Ram Agro AI — unread reply")
                state.busy -> t("Ram Agro AI — जवाब देखें", "Ram Agro AI — view reply")
                else -> t("Ram Agro AI — फिर खोलें", "Ram Agro AI — reopen")
            }
            Surface(
                onClick = onReveal,
                color = panel,
                contentColor = green,
                shape = CircleShape,
                border = BorderStroke(1.5.dp, green),
                shadowElevation = 4.dp,
                modifier = Modifier.offset {
                    IntOffset(insetPx + farmBubblePosition(x, roomX),
                        insetPx + farmBubblePosition(y, roomY))
                }.size(bubbleSize).pointerInput(roomX, roomY) {
                    detectDragGestures { change, delta ->
                        change.consume()
                        if (roomX > 0f) x = (x + delta.x / roomX).coerceIn(0f, 1f)
                        if (roomY > 0f) y = (y + delta.y / roomY).coerceIn(0f, 1f)
                    }
                }.semantics { contentDescription = label }.testTag("farm_inline_bubble"),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Eco, contentDescription = null, modifier = Modifier.size(28.dp))
                    if (state.busy) {
                        CircularProgressIndicator(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(13.dp),
                            color = green, strokeWidth = 1.5.dp)
                    } else if (state.unread) {
                        Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(10.dp)
                            .background(green, CircleShape).testTag("farm_inline_unread"))
                    }
                }
            }
        } else {
            // Keep the underlying page touchable in the upper part of the actual measured viewport.
            val maxPanelHeight = maxHeight * (if (tall) .88f else .60f)
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 6.dp)
                    .fillMaxWidth().height(maxPanelHeight.coerceAtLeast(0.dp)).testTag("farm_inline_reply"),
                color = panel, contentColor = fg, shape = RoundedCornerShape(26.dp),
                border = BorderStroke(1.dp, green.copy(alpha = .8f)),
                shadowElevation = 6.dp,
            ) {
                val header: @Composable () -> Unit = {
                    Box(Modifier.fillMaxWidth().height(26.dp)
                        .pointerInput(dragThreshold) {
                            var drag = 0f
                            detectVerticalDragGestures(
                                onDragStart = { drag = 0f },
                                onDragEnd = {
                                    if (drag > dragThreshold) onHide()
                                    else if (drag < -dragThreshold) tall = true
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f },
                            ) { change, dy -> change.consume(); drag += dy }
                        }.clickable(onClick = onHide)
                        .semantics { contentDescription = t("जवाब छिपाएँ", "Hide reply") }
                        .testTag("farm_inline_drag_handle"),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.width(40.dp).height(4.dp).background(muted, CircleShape))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Eco, null, tint = green, modifier = Modifier.size(24.dp))
                        Text("Ram Agro AI", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = fg)
                        TextButton(onClick = onHide, modifier = Modifier.testTag("farm_inline_hide")) {
                            Text(t("छिपाएँ", "Hide"), color = green)
                        }
                    }
                }
                val body: @Composable () -> Unit = {
                    if (state.question.isNotBlank()) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            Surface(color = green.copy(alpha = .14f), shape = RoundedCornerShape(16.dp)) {
                                Text(state.question, Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, color = fg)
                            }
                        }
                    }
                    if (state.reply.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Eco, null, tint = green, modifier = Modifier.size(20.dp))
                            Text(state.reply, Modifier.weight(1f).testTag("farm_inline_live_text"),
                                style = MaterialTheme.typography.bodyMedium, color = fg)
                        }
                    }
                    if (state.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = green, strokeWidth = 2.dp)
                            Text(when {
                                state.phase == FarmInlinePhase.Preparing -> t("AI चैट तैयार हो रही है…", "Preparing AI chat…")
                                state.reply.isBlank() -> t("AI के पहले जवाब का इंतज़ार…", "Waiting for AI to start replying…")
                                else -> t("जवाब आ रहा है…", "Replying…")
                            }, color = fg)
                        }
                        Text(t("छिपाने से जवाब नहीं रुकेगा। Android बैकग्राउंड काम रोक सकता है।",
                            "Hiding does not stop this reply. Android may interrupt background work."),
                            style = MaterialTheme.typography.bodySmall, color = muted)
                    } else when (state.phase) {
                        FarmInlinePhase.Stopped -> Text(t("अनुरोध रोक दिया गया।", "Request stopped."), color = muted)
                        FarmInlinePhase.NeedsSetup -> Text(t("AI सेटअप बाकी है। सवाल अभी भेजा नहीं गया।",
                            "AI setup is required. The question has not been sent."), color = muted)
                        FarmInlinePhase.Failed -> Text(t("अभी जवाब शुरू नहीं हो पाया या फिर से नहीं जुड़ पाया।",
                            "Could not start or reconnect. Please review chat history before retrying."), color = muted)
                        FarmInlinePhase.NoReply -> Text(t("जवाब नहीं आया। पूरी चैट में सवाल देखें, इंटरनेट जाँचें और ज़रूरत हो तो फिर प्रयास करें।",
                            "No answer arrived. Open full chat to review the saved question, check your connection and retry if needed."), color = muted)
                        else -> Unit
                    }
                    if (state.hasThread) {
                        // Same-thread handoff; the restricted inline path is one plain-text question only.
                        Text(t("अगला सवाल उसी पूरी चैट में लिखें।", "Continue in the same full chat for follow-up questions."),
                            style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                val actions: @Composable () -> Unit = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.busy) TextButton(onClick = onStop,
                            modifier = Modifier.testTag("farm_inline_stop").heightIn(min = 48.dp)) {
                            Text(t("रोकें", "Stop"), color = if (dark) Color(0xFFFFB4AB) else Color(0xFF9C2525))
                        }
                        if (state.hasThread) Button(onClick = onFullChat,
                            colors = ButtonDefaults.buttonColors(containerColor = green,
                                contentColor = if (dark) Color(0xFF172719) else Color.White),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("farm_inline_open_chat")) {
                            Text(t("पूरी चैट", "Full chat"))
                        }
                        if (state.phase == FarmInlinePhase.NeedsSetup) Button(onClick = onOpenDraft,
                            colors = ButtonDefaults.buttonColors(containerColor = green,
                                contentColor = if (dark) Color(0xFF172719) else Color.White),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("farm_inline_open_unsent")) {
                            Text(t("चैट ड्राफ्ट खोलें", "Open chat draft"))
                        }
                        if (!state.busy) TextButton(onClick = onClose,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("farm_inline_close")) {
                            Text(t("बंद करें", "Close"), color = fg)
                        }
                    }
                }
                // Pin Stop/Full chat beneath the independently scrolling reply in normal
                // viewports. In exceptionally short or large-font windows everything
                // remains reachable through the same scroll (no clipped controls).
                val compact = maxPanelHeight < 225.dp || density.fontScale > 1.35f
                val replyScroll = rememberScrollState()
                var previousMax by remember { mutableIntStateOf(0) }
                LaunchedEffect(replyScroll.maxValue) {
                    val max = replyScroll.maxValue
                    if (!compact && max != Int.MAX_VALUE && !replyScroll.isScrollInProgress &&
                        replyScroll.value >= previousMax) replyScroll.scrollTo(max)
                    if (max != Int.MAX_VALUE) previousMax = max
                }
                Column(Modifier.fillMaxSize().then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    header()
                    Column(Modifier.fillMaxWidth().then(
                        if (compact) Modifier else Modifier.weight(1f).verticalScroll(replyScroll)),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) { body() }
                    actions()
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
    }
}
