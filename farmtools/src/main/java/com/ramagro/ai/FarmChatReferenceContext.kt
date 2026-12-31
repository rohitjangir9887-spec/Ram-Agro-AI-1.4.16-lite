package com.ramagro.ai

/** Selects small, bundled public evidence cards for ordinary chat. This is retrieval at inference
 * time, not model training. No farm DB, GPS, previous conversation, network or account access.
 */
object FarmChatReferenceContext {
    fun forQuestion(question: String?): String? {
        val current = question?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Reviewed farm drafts already attach their matching cards; do not double the prompt.
        // An OCR/vision payload is not routed into this selector by the chat caller.
        if (current.startsWith("Farm question: ") || current.length > FarmAskDraftContract.MAX_QUESTION_LENGTH) return null
        return CropDiseaseReference.prompt(CropDiseaseReference.forQuestion(current, observation = null))
    }

    /** App advice scope; no guarantee of diagnosis or current data based on static cards. */
    val adviceGuidance = "For crop care, clarify only essential missing facts such as crop, growth stage and symptoms before precise advice. " +
        "Prefer practical observation, preventative and integrated management steps. Distinguish offline reference checks from current retrieved evidence. " +
        "For fertilizer or irrigation calculations use user-entered area, units, crop stage, locally applicable rates and soil/weather data when supplied; do not invent them. " +
        "Use a verified matching treatment source, respect the product label and local rules, and advise confirmation with the local KVK for uncertain diagnoses or treatments. " +
        "If no matching card is provided, say so when relevant; do not claim access to farm records, trained proprietary crop data, live market or weather information."
}
