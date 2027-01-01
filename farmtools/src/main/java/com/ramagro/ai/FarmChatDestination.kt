package com.ramagro.ai

/** Private chat links: exact parameter-free identifiers, never external intents or actions. */
enum class FarmChatDestination(val route: String) {
    HOME("home"), WEATHER("weather"), SCANNER("scanner"), MAP("map"), FARMS("farms"), REPORTS("reports"), CALCULATOR("calculator"),
    AGRIGPT("agrigpt"), SCHEMES("schemes"), CALENDAR("calendar"), DIARY("diary"), SEED_WATER("graincalc"),
    PERSONAL_SLIP("token"), NATURAL("natural"), ARTICLES("articles"), PRIVATE_NOTES("community"), NOTICES("notifications"), PROFILE("profile");
    val url: String get() = "lastchat://farm/$route"
    companion object {
        const val EXTRA_ROUTE = "com.ramagro.ai.extra.FARM_CHAT_ROUTE"
        fun fromUrl(url: String): FarmChatDestination? = when (url) { "lastchat://farm/radar" -> REPORTS; "lastchat://farm/crops" -> FARMS; else -> entries.firstOrNull { it.url == url } }
        fun fromRoute(route: String?): FarmChatDestination? = when (route) { "radar" -> REPORTS; "crops" -> FARMS; else -> entries.firstOrNull { it.route == route } }
        val replyGuidance: String = "For Indian farmers begin with one practical next step, explain unfamiliar units and ask for missing crop stage or soil test before recommending inputs. For mandi comparisons distinguish the trade date, market, grade, unit and transport deductions. For natural farming distinguish local experience from verified evidence. For farming questions answer in the user's language, with concise Markdown headings, bullets, and bold key facts. Prefer short two-column mobile-friendly tables or lists; preserve verified units. Embed a useful relevant public reference photo only from actual successful authorized tool results, with source URL and attribution; never invent image URLs. " +
            "If app data was not explicitly shared, say you cannot read it. Do not claim to have opened a screen or inspected a field; claim information was retrieved only if a successful search result supports it. " +
            "Offer relevant native page links for the user to tap: " + entries.filterNot { it == MAP || it == DIARY }.joinToString(", ") { "${if (it == AGRIGPT) "farming_references" else it.route}=${it.url}" } +
            ". Only these exact links work; add no parameters. Public references include ICAR (https://icar.org.in/), local KVK, Open-Meteo (https://open-meteo.com/) and IMD warnings (https://mausam.imd.gov.in/). If public research was explicitly requested and successful search results are available, cite their actual source URLs. Otherwise label Google Search or Google Images links as browser links, not fetched evidence; use only public crop/topic terms, never private names, location, notes or photo data. Do not automatically upload photos or perform actions. Never invent diagnoses, alerts, prices or pesticide doses."
    }
}
