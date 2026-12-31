package me.rerere.rikkahub.ui.activity

/** An Activity-owned reference, not the owner of an accepted application-scoped request. */
internal class InlineFarmReplyBinding<T : Any>(
    private val retain: (T) -> Unit,
    private val release: (T) -> Unit,
    private val stop: (T) -> Unit,
) {
    private var bound: T? = null
    private var opened = false
    private var stopped = false

    fun start(id: T, dispatch: (T) -> Unit) {
        attach(id)
        dispatch(id)
    }

    /** Recreating the result UI must never execute the earlier user turn again. */
    fun restore(id: T) {
        attach(id)
    }

    private fun attach(id: T) {
        check(!opened) { "Inline reply already attached" }
        retain(id)
        bound = id
        opened = true
    }

    fun stopExplicitly() {
        val id = bound ?: return
        if (stopped) return
        stopped = true
        stop(id)
    }

    fun detach() {
        val id = bound ?: return
        bound = null
        release(id)
    }
}
