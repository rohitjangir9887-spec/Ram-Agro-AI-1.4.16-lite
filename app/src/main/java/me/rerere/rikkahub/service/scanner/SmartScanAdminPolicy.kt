package me.rerere.rikkahub.service.scanner

internal data class SmartScanAdminLimits(val timeoutSeconds: Int = 90, val retentionDays: Int = 0, val referenceLimit: Int = 6) {
    fun validated(): SmartScanAdminLimits = SmartScanAdminLimits(timeoutSeconds.takeIf { it in timeouts } ?: 90,
        retentionDays.takeIf { it in retentions } ?: 0, referenceLimit.takeIf { it in 3..6 } ?: 6)
    companion object {
        val timeouts = listOf(45, 60, 90)
        val retentions = listOf(0, 7, 30, 90)
    }
}
internal fun SmartScanJob.expiredCache(now: Long, limits: SmartScanAdminLimits): Boolean =
    phase == SmartScanPhase.COMPLETED && completedAtMs > 0 && now >= completedAtMs &&
        limits.retentionDays in listOf(7, 30, 90) && now - completedAtMs >= limits.retentionDays * 24 * 60 * 60_000L
