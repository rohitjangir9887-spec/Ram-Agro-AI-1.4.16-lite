package com.ramagro.ai.ui.screens

/** Local-only transcript state. The epoch rejects late service callbacks after Stop/Cancel. */
internal enum class FarmVoiceMode { Device, System }
internal enum class FarmVoicePhase { Ready, Permission, Starting, Listening, Finishing, Review, Failed }
internal enum class FarmVoiceError { Permission, Unavailable, NoSpeech, Timeout, Interrupted, Service }

internal data class FarmVoiceState(
    val epoch: Long = 0L,
    val phase: FarmVoicePhase = FarmVoicePhase.Ready,
    val mode: FarmVoiceMode = FarmVoiceMode.Device,
    val transcript: String = "",
    val base: String = "",
    val rms: Float = 0f,
    val error: FarmVoiceError? = null,
) {
    val busy get() = phase in setOf(FarmVoicePhase.Permission, FarmVoicePhase.Starting,
        FarmVoicePhase.Listening, FarmVoicePhase.Finishing)
    val activeMic get() = phase in setOf(FarmVoicePhase.Starting, FarmVoicePhase.Listening, FarmVoicePhase.Finishing)
    val canUse get() = !busy && transcript.isNotBlank()

    fun begin(mode: FarmVoiceMode, granted: Boolean): FarmVoiceState = if (busy) this else copy(
        epoch = epoch + 1, mode = mode, phase = if (granted) FarmVoicePhase.Starting else FarmVoicePhase.Permission,
        base = transcript.trim(), error = null, rms = 0f,
    )
    fun permission(id: Long, granted: Boolean, foreground: Boolean): FarmVoiceState = when {
        id != epoch || phase != FarmVoicePhase.Permission -> this
        !granted -> fail(id, FarmVoiceError.Permission)
        !foreground -> fail(id, FarmVoiceError.Interrupted)
        else -> copy(phase = FarmVoicePhase.Starting)
    }
    fun ready(id: Long) = if (id == epoch && phase == FarmVoicePhase.Starting) copy(phase = FarmVoicePhase.Listening) else this
    fun volume(id: Long, db: Float) = if (id == epoch && phase == FarmVoicePhase.Listening && db.isFinite())
        copy(rms = ((db + 2f) / 18f).coerceIn(0f, 1f)) else this
    fun partial(id: Long, words: String): FarmVoiceState = if (id == epoch && activeMic && words.isNotBlank())
        copy(transcript = merge(base, words)) else this
    fun stop(id: Long) = if (id == epoch && activeMic && phase != FarmVoicePhase.Finishing)
        copy(phase = FarmVoicePhase.Finishing, rms = 0f) else this
    fun result(id: Long, words: String): FarmVoiceState = if (id != epoch || !activeMic) this
        else if (words.isBlank()) fail(id, FarmVoiceError.NoSpeech)
        else copy(epoch = epoch + 1, phase = FarmVoicePhase.Review, transcript = merge(base, words), base = "", rms = 0f)
    fun fail(id: Long, reason: FarmVoiceError): FarmVoiceState = if (id != epoch || !busy) this else copy(
        epoch = epoch + 1, phase = FarmVoicePhase.Failed, error = reason, base = "", rms = 0f,
    )
    fun edit(text: String): FarmVoiceState = if (busy) this else copy(transcript = text.take(MAX_LENGTH))

    private fun merge(prefix: String, words: String) = listOf(prefix.trim(), words.trim())
        .filter(String::isNotBlank).joinToString(" ").take(MAX_LENGTH)

    companion object { const val MAX_LENGTH = 1200 }
}

/** Match installed locale or an explicitly language-wide model (never another region). */
internal fun farmVoiceHasInstalledLanguage(language: String, installed: List<String>): Boolean =
    installed.any { model ->
        val locale = model.replace('_', '-').lowercase(java.util.Locale.ROOT)
        val requested = language.lowercase(java.util.Locale.ROOT)
        locale == requested || locale == requested.substringBefore('-')
    }
