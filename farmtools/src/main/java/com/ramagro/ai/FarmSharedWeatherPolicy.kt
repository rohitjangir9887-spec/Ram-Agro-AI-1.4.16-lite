package com.ramagro.ai

/** The only implicit native forecast reuse: a previously consented host weather selection
 * resolved locally to the exact same public catalogue town currently selected in Farm.
 */
internal enum class FarmForecastDecision { Unspecified, Allowed, Offline }

internal object FarmSharedWeatherPolicy {
    fun canReuse(hostPublicId: String?, nativePublicId: String?): Boolean =
        !hostPublicId.isNullOrBlank() && hostPublicId == nativePublicId

    /** Only the same previously approved town; an explicit offline choice overrides host reuse. */
    fun canAutoLoad(hostPublicId: String?, nativePublicId: String?, decision: FarmForecastDecision): Boolean =
        !nativePublicId.isNullOrBlank() && decision != FarmForecastDecision.Offline &&
            (decision == FarmForecastDecision.Allowed || canReuse(hostPublicId, nativePublicId))
}
