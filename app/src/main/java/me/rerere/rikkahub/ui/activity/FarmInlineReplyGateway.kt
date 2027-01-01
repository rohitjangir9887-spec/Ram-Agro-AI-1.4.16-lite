package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import com.ramagro.ai.FarmAskDraftContract
import com.ramagro.ai.FarmInlineContent
import com.ramagro.ai.FarmInlineReplyGateway
import com.ramagro.ai.FarmInlineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatPersistenceMode
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.share.ResolvedSharePayload
import me.rerere.rikkahub.share.putResolvedSharePayload
import kotlin.uuid.Uuid

/** The farm module receives a text-only session capability, not SettingsStore or ChatService. */
internal class AppFarmInlineReplyGateway(
    private val settingsStore: SettingsStore,
    private val chat: ChatService,
) : FarmInlineReplyGateway {
    private var thread: Pair<Uuid, InlineFarmReplyBinding<Uuid>>? = null

    private fun newBinding() = InlineFarmReplyBinding<Uuid>(
        retain = { chat.addConversationReference(it, scheduleMemoryMaintenance = false) },
        release = { chat.removeConversationReference(it, scheduleMemoryMaintenance = false) },
        stop = { chat.stopGeneration(it) },
    )

    override suspend fun start(question: String): FarmInlineStart {
        check(thread == null)
        require(FarmAskDraftContract.validQuestion(question))
        val assistant = resolveConfirmedFarmPhotoAssistant(settingsStore.settingsFlow.first { !it.init })
            ?: return FarmInlineStart.NeedsSetup
        val id = Uuid.random()
        val conversation = Conversation.ofId(id = id, assistantId = assistant.id, messages = emptyList())
            .copy(title = question.take(60), enabledLorebookIds = emptySet(), enabledAdditionalContextIds = emptySet())
        chat.ensureConversationPersistenceMode(id, ChatPersistenceMode.PERSIST_ON_REPLY)
        chat.saveConversation(id, conversation, preserveConsolidation = true)
        currentCoroutineContext().ensureActive()
        // From this point there are no suspensions: attach, dispatch exactly once, return receipt.
        val binding = newBinding()
        try {
            binding.start(id) { accepted ->
                chat.sendMessage(accepted, listOf(UIMessagePart.Text(question)),
                    persistenceMode = ChatPersistenceMode.PERSIST_ON_REPLY,
                    userInitiated = true, isolatedFarmQuestion = true)
            }
        } catch (failure: Exception) {
            binding.detach()
            throw failure
        }
        thread = id to binding
        return FarmInlineStart.Accepted(id.toString())
    }

    override suspend fun restore(acceptedId: String): Boolean {
        check(thread == null)
        val id = runCatching { Uuid.parse(acceptedId) }.getOrNull() ?: return false
        val saved = chat.ensureConversationLoaded(id) ?: return false
        // No arbitrary unaccepted draft, replay, attachment, or external activity input.
        val firstUser = saved.currentMessages.firstOrNull { it.role == MessageRole.USER }
        if (!FarmAskDraftContract.validQuestion((firstUser?.parts?.singleOrNull() as? UIMessagePart.Text)?.text) &&
            !chat.isGenerating(id)) return false
        currentCoroutineContext().ensureActive()
        val binding = newBinding()
        binding.restore(id)
        thread = id to binding
        return true
    }

    private fun owned(id: String): Pair<Uuid, InlineFarmReplyBinding<Uuid>>? =
        thread?.takeIf { it.first.toString() == id }

    override fun observe(acceptedId: String): Flow<FarmInlineContent> {
        val id = requireNotNull(owned(acceptedId)).first
        return combine(chat.getConversationFlow(id), chat.getGenerationJobStateFlow(id)) { conversation, generation ->
            // Existing full-chat history can evolve; show only the latest actual accepted text turn.
            val messages = conversation.currentMessages
            val latestUser = messages.indexOfLast { it.role == MessageRole.USER }
            val question = messages.getOrNull(latestUser)?.toContentText().orEmpty()
            val reply = messages.drop(latestUser + 1).lastOrNull { it.role == MessageRole.ASSISTANT }
                ?.toContentText().orEmpty()
            FarmInlineContent(question, reply, generation != null)
        }
    }

    override fun stop(acceptedId: String) { owned(acceptedId)?.second?.stopExplicitly() }

    override fun detach(acceptedId: String) {
        val active = owned(acceptedId) ?: return
        thread = null
        active.second.detach()
    }

    override fun openFullChat(context: Context, acceptedId: String): Boolean {
        val id = owned(acceptedId)?.first ?: return false
        return runCatching {
            context.startActivity(Intent(context, RouteActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(RouteActivity.EXTRA_CONVERSATION_ID, id.toString())
            })
        }.isSuccess
    }

    override fun openUnsentDraft(context: Context, question: String): Boolean {
        if (thread != null || !FarmAskDraftContract.validQuestion(question)) return false
        return runCatching {
            context.startActivity(Intent(context, RouteActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putResolvedSharePayload(ResolvedSharePayload(
                    text = question, mimeType = "text/plain", attachments = emptyList(), reviewedFarmTextDraft = true,
                ))
            })
        }.isSuccess
    }
}
