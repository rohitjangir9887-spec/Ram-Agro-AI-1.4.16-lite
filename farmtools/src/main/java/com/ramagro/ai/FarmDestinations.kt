package com.ramagro.ai

/** Native destinations; onboarding is the first-run gate. No URL handlers or exported route shortcuts. */
internal object FarmDestinations {
    val pages = setOf("home", "weather", "scanner", "report", "reports", "farms",
        "calculator", "graincalc", "token", "natural", "community", "agrigpt",
        "schemes", "articles", "profile", "notifications", "search", "services", "calendar")
    fun canonical(route: String): String = when (route) {
        "map", "diary", "crops" -> "farms"
        "radar" -> "reports"
        else -> route
    }
    fun restore(saved: List<String>): List<String> =
        listOf("home") + saved.map(::canonical).filter { it in pages && it != "home" }.takeLast(63)

    /** The installed host owns the one shared Weather page. Standalone Farm Tools retains its native fallback. */
    fun usesCanonicalWeatherHost(embeddedLaunch: Boolean, route: String): Boolean =
        embeddedLaunch && canonical(route) == "weather"

    /** Forwarding a restored/direct Weather entry must not leave hidden legacy Weather on Back. */
    fun stackAfterWeatherForward(stack: List<String>): List<String> =
        restore(stack.filterNot { canonical(it) == "weather" })

    fun exitAfterWeatherForward(stack: List<String>, directHostEntry: Boolean): Boolean =
        stack.lastOrNull() == "weather" && directHostEntry && stackAfterWeatherForward(stack) == listOf("home")

    /** Embedded top-level tabs replace their farm stack; Home returns to the existing host activity. */
    fun embeddedTabStack(route: String): List<String>? =
        if (route in setOf("reports", "scanner", "services", "profile")) listOf("home", route) else null

    /** Only actual embedded launches may return to the host from their first native page. */
    fun directHostEntry(embeddedLaunch: Boolean, route: String): Boolean =
        embeddedLaunch && canonical(route) in pages && canonical(route) != "home"

    /** A restored embedded Farm activity can be task root; then finishing alone exits the app. */
    fun needsHostRecovery(embeddedLaunch: Boolean, taskRoot: Boolean): Boolean = embeddedLaunch && taskRoot

    /** Direct host launches exit the Farm activity when its initial native page is popped. */
    fun backAction(stack: List<String>, directHostEntry: Boolean): FarmBackAction = when {
        stack.size <= 1 -> FarmBackAction.Home
        directHostEntry && stack.size == 2 && stack.first() == "home" -> FarmBackAction.ExitHost
        else -> FarmBackAction.Pop
    }
}

internal enum class FarmBackAction { Home, ExitHost, Pop }

/** A new Scan entry always starts clean unless the initiating action supplied a photo explicitly. */
internal data class FarmScannerEntry(val mode: String = "disease", val image: String = "")

internal fun farmScannerEntryForNavigation(current: String?, target: String,
    requested: FarmScannerEntry = FarmScannerEntry()): FarmScannerEntry? =
    requested.takeIf { target == "scanner" && current != target }

/** Keep abandoned picker launches in flight until their own callback, never accept them on a later visit. */
internal enum class FarmHomePhotoRequest {
    IDLE, AWAITING_RESULT, IGNORE_RESULT;

    fun afterRouteChange(route: String) =
        if (this == AWAITING_RESULT && route != "home") IGNORE_RESULT else this

    fun accepts(route: String) = this == AWAITING_RESULT && route == "home"
}

/** Explicit internal launch targets shared by host Home and the non-exported Farm activity. */
enum class FarmEntry(val route: String) {
    Home("home"), CropObservation("scanner"), FieldMap("map"), MyFarms("farms"),
    CropCalendar("calendar"), RainIrrigation("weather"), Fertilizer("calculator"),
    SeedWater("graincalc"), FarmDiary("diary"), GovtSchemes("schemes"),
    CropAdvice("agrigpt"), SavedRecords("reports"), Tools("services"), Profile("profile"), Natural("natural"), Notices("notifications");
    companion object {
        const val EXTRA = "com.ramagro.ai.FARM_ENTRY"
        const val EXTRA_REPORT_REVIEW_URI = "com.ramagro.ai.LOCAL_REPORT_REVIEW_URI"
        fun parse(value: String?): FarmEntry = when (value) { "PestObservation" -> SavedRecords; "MyCrops" -> MyFarms; else -> entries.firstOrNull { it.name == value } ?: Home }
    }
}
