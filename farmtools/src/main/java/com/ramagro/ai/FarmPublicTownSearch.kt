package com.ramagro.ai

/** Read-only bridge to the same offline directory used by the native farm map/weather tools.
 * The caller supplies a public town search string, not a GPS point, private address or farm record.
 */
object FarmPublicTownSearch {
    data class PublicTown(
        val id: Long,
        val name: String,
        val district: String,
        val state: String,
        val latitude: Double,
        val longitude: Double,
    )

    fun matches(query: String, language: String, limit: Int = 6): List<PublicTown> =
        FarmForecastCatalog.matches(query, limit.coerceIn(1, 20)).mapNotNull { town ->
            val id = town.publicId.toLongOrNull()?.takeIf { it > 0 && it != Long.MAX_VALUE }
                ?: return@mapNotNull null
            val hindi = language == "hi"
            // Canonical state stays English, so the regional crop profile is stable when UI language changes.
            PublicTown(id, if (hindi) town.village else town.nameEn,
                if (hindi) town.district else town.districtEn,
                town.stateEn, town.lat, town.lng)
        }
}
