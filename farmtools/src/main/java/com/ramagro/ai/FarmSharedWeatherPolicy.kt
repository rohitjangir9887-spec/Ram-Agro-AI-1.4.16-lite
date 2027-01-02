package com.ramagro.ai

/** The only implicit native forecast reuse: a previously consented host weather selection
 * resolved locally to the exact same public catalogue town currently selected in Farm.
 */
internal enum class FarmForecastDecision { Unspecified, Allowed, Offline }

internal object FarmSharedWeatherPolicy {
    fun canReuse(hostPublicId: String?, nativePublicId: String?): Boolean =
        !hostPublicId.isNullOrBlank() && hostPublicId == nativePublicId

    /** A host selection may populate an empty native selection or replace one actually inherited
     * from the host. An independently selected native town, even if equal to the current host,
     * does not become inherited merely because the same page was opened. */
    fun canInheritHostTown(hostPublicId: String?, nativePublicId: String?, inheritedPublicId: String?): Boolean =
        !hostPublicId.isNullOrBlank() && (nativePublicId.isNullOrBlank() || nativePublicId == inheritedPublicId)

    /** Clear a forgotten/unresolved shared selection without destroying an independently chosen town. */
    fun shouldClearInheritedTown(hostPublicId: String?, nativePublicId: String?, inheritedPublicId: String?): Boolean =
        hostPublicId.isNullOrBlank() && !nativePublicId.isNullOrBlank() && nativePublicId == inheritedPublicId

    /** Only the same previously approved town; an explicit offline choice overrides host reuse. */
    fun canAutoLoad(hostPublicId: String?, nativePublicId: String?, decision: FarmForecastDecision): Boolean =
        !nativePublicId.isNullOrBlank() && decision != FarmForecastDecision.Offline &&
            (decision == FarmForecastDecision.Allowed || canReuse(hostPublicId, nativePublicId))
}
