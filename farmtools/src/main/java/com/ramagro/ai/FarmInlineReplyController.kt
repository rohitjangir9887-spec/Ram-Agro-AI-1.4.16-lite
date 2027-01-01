package com.ramagro.ai

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Narrow, app-owned handoff. The standalone farm module has no AI credentials, provider,
 * arbitrary chat lookup, or device-wide overlay permission. The host implementation owns
 * only a single explicitly submitted, isolated text conversation.
 */
interface FarmInlineReplyOwner {
    fun createFarmInlineReplyGateway(): FarmInlineReplyGateway
}

interface FarmInlineReplyGateway {
    suspend fun start(question: String): FarmInlineStart
    suspend fun restore(acceptedId: String): Boolean
    fun observe(acceptedId: String): Flow<FarmInlineContent>
    fun stop(acceptedId: String)
    fun detach(acceptedId: String)
    fun openFullChat(context: Context, acceptedId: String): Boolean
    fun openUnsentDraft(context: Context, question: String): Boolean
}

sealed interface FarmInlineStart {
    data class Accepted(val id: String) : FarmInlineStart
    data object NeedsSetup : FarmInlineStart
}

/** Screen-scoped state; the host retains a ChatService reference, never ownership of generation. */
class FarmInlineReplyController(
    application: Application,
    private val saved: SavedStateHandle,
) : AndroidViewModel(application) {
    private val gateway = (application as? FarmInlineReplyOwner)?.createFarmInlineReplyGateway()
    val available: Boolean get() = gateway != null
    private val mutable = MutableStateFlow(FarmInlineReplyState())
    val state: StateFlow<FarmInlineReplyState> = mutable.asStateFlow()
    private var preparing: Job? = null
    private var observing: Job? = null

    init {
        val id = saved.get<String>(KEY_ID)
        if (id != null && gateway != null) {
            val host = gateway
            val wasStopped = saved.get<Boolean>(KEY_STOPPED) == true
            mutable.value = FarmInlineReplyState(
                phase = if (wasStopped) FarmInlinePhase.Stopped else FarmInlinePhase.Preparing,
                acceptedId = id, collapsed = saved.get<Boolean>(KEY_COLLAPSED) == true,
                unread = saved.get<Boolean>(KEY_UNREAD) == true,
            )
            preparing = viewModelScope.launch {
                try {
                    // Reattach a previously accepted ID only; process/activity recreation never sends.
                    if (host.restore(id)) {
                        if (!wasStopped && mutable.value.phase == FarmInlinePhase.Stopped) host.stop(id)
                        observe(host, id)
                    } else {
                        host.detach(id)
                        forgetThread()
                        update(mutable.value.copy(phase = FarmInlinePhase.Failed, acceptedId = null))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    host.detach(id)
                    forgetThread()
                    update(mutable.value.copy(phase = FarmInlinePhase.Failed, acceptedId = null))
                }
            }
        }
    }

    /** Returns true when an explicit foreground action took ownership of the new question. */
    fun submit(question: String): Boolean {
        val host = gateway ?: return false
        val exact = question.trim()
        if (!FarmAskDraftContract.validQuestion(exact) || mutable.value.active) return false
        update(FarmInlineReplyState(phase = FarmInlinePhase.Preparing, question = exact))
        preparing = viewModelScope.launch {
            try {
                when (val result = host.start(exact)) {
                    FarmInlineStart.NeedsSetup -> update(mutable.value.copy(phase = FarmInlinePhase.NeedsSetup))
                    is FarmInlineStart.Accepted -> {
                        saved[KEY_ID] = result.id
                        update(mutable.value.copy(acceptedId = result.id, phase = FarmInlinePhase.Replying))
                        observe(host, result.id)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                update(mutable.value.copy(phase = FarmInlinePhase.Failed))
            }
        }
        return true
    }

    fun reveal(): Boolean {
        if (!mutable.value.active) return false
        update(mutable.value.copy(collapsed = false, unread = false))
        return true
    }

    fun hide() {
        if (mutable.value.active) update(mutable.value.copy(collapsed = true, unread = false))
        // The expanded panel leaves composition; only the bubble observes the same reply.
        // No generation is canceled. Leaving the whole screen detaches the reference.
    }

    fun stop() {
        val current = mutable.value
        if (!current.busy) return
        update(current.copy(phase = FarmInlinePhase.Stopped, unread = false))
        if (current.acceptedId == null) preparing?.cancel()
        else gateway?.stop(current.acceptedId)
    }

    /** Close only a settled/stopped presentation; explicit Stop is the cancellation action. */
    fun close() {
        val current = mutable.value
        if (current.busy) return
        preparing?.cancel()
        observing?.cancel()
        current.acceptedId?.let { gateway?.detach(it) }
        forgetThread()
        update(FarmInlineReplyState())
    }

    fun openFullChat(context: Context): Boolean {
        val id = mutable.value.acceptedId ?: return false
        return gateway?.openFullChat(context, id) == true
    }

    fun openUnsentDraft(context: Context): Boolean {
        val current = mutable.value
        if (current.phase != FarmInlinePhase.NeedsSetup || !FarmAskDraftContract.validQuestion(current.question)) return false
        return gateway?.openUnsentDraft(context, current.question) == true
    }

    private fun observe(host: FarmInlineReplyGateway, id: String) {
        observing?.cancel()
        observing = viewModelScope.launch {
            try {
                host.observe(id).collect { result ->
                    val current = mutable.value
                    if (current.acceptedId == id) update(current.showContent(result))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (mutable.value.acceptedId == id && mutable.value.phase != FarmInlinePhase.Stopped)
                    update(mutable.value.copy(phase = FarmInlinePhase.Failed))
            }
        }
    }

    private fun forgetThread() {
        saved.remove<String>(KEY_ID)
        saved.remove<Boolean>(KEY_STOPPED)
    }

    private fun update(value: FarmInlineReplyState) {
        mutable.value = value
        saved[KEY_COLLAPSED] = value.collapsed
        saved[KEY_UNREAD] = value.unread
        saved[KEY_STOPPED] = value.phase == FarmInlinePhase.Stopped
    }

    override fun onCleared() {
        preparing?.cancel()
        observing?.cancel()
        mutable.value.acceptedId?.let { gateway?.detach(it) }
        // No stop: accepted work is owned by the host's application scope.
        super.onCleared()
    }

    private companion object {
        const val KEY_ID = "farm_inline_accepted_thread"
        const val KEY_COLLAPSED = "farm_inline_collapsed"
        const val KEY_UNREAD = "farm_inline_unread"
        const val KEY_STOPPED = "farm_inline_stopped"
    }
}
