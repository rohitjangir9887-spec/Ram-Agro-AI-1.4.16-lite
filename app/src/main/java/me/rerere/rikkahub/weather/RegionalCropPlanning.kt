package me.rerere.rikkahub.weather

import me.rerere.rikkahub.weather.RegionalCrop.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Regional crop planning, not a sowing prescription or a live district acreage ranking.
 * Source notes: docs/audits/2027-01-02-regional-crop-planning.md.
 * Names are factual crop labels; no model values, seed rates, chemical doses or dates are invented.
 */
internal enum class RegionalCrop(val en: String, val hi: String, val artwork: String = "sprout") {
    Wheat("Wheat", "गेहूँ"), Rice("Rice (paddy)", "धान"), Barley("Barley", "जौ"),
    Mustard("Mustard", "सरसों"), Chickpea("Chickpea", "चना"), Lentil("Lentil", "मसूर"),
    Maize("Maize", "मक्का", "corn"), Bajra("Pearl millet", "बाजरा"),
    Sorghum("Sorghum", "ज्वार"), Ragi("Finger millet", "रागी"),
    Moong("Green gram", "मूँग"), Urad("Black gram", "उड़द"),
    Tur("Pigeon pea", "अरहर"), Guar("Cluster bean", "ग्वार"), Moth("Moth bean", "मोठ"),
    Cowpea("Cowpea", "लोबिया"), Groundnut("Groundnut", "मूँगफली"),
    Soybean("Soybean", "सोयाबीन"), Cotton("Cotton", "कपास"),
    Sesame("Sesame", "तिल"), Cumin("Cumin", "जीरा"), Linseed("Linseed", "अलसी"),
    Safflower("Safflower", "कुसुम"), Sunflower("Sunflower", "सूरजमुखी", "sunflower"),
    Castor("Castor", "अरंडी"), Jute("Jute", "जूट"), Sugarcane("Sugarcane", "गन्ना"),
    Peas("Peas", "मटर", "peas"), Potato("Potato", "आलू", "potato"),
    Onion("Onion", "प्याज", "onion"), Watermelon("Watermelon", "तरबूज"),
    Muskmelon("Muskmelon", "खरबूजा"), Cucumber("Cucumber", "खीरा", "cucumber"),
    Coconut("Coconut", "नारियल"), Arecanut("Arecanut", "सुपारी"),
    Pepper("Black pepper", "काली मिर्च"), Cardamom("Cardamom", "इलायची"),
    Banana("Banana", "केला"), Cashew("Cashew", "काजू"), Tapioca("Cassava", "कसावा"),
    Ginger("Ginger", "अदरक"), Turmeric("Turmeric", "हल्दी"),
    Tea("Tea", "चाय"), Apple("Apple", "सेब"), Buckwheat("Buckwheat", "कुट्टू"),
    Vegetables("Local vegetables", "स्थानीय सब्जियाँ");

    fun label(language: String) = if (language == "hi") hi else en
}

internal enum class RegionalSeason {
    Rabi, Kharif, Zaid, TamilNavarai, TamilKar, TamilSamba, Tropical
}
internal enum class CropWeatherEvidence { Missing, Stale, Incomplete, Available }
internal enum class CropRegionSource { SelectedTown, ApproximatePublicTown }
internal data class CropRegionHint(val state: String, val label: String)
internal data class RegionalCropPlan(
    val region: String,
    val source: CropRegionSource,
    val season: RegionalSeason,
    val date: LocalDate,
    val crops: List<RegionalCrop>,
    val evidence: CropWeatherEvidence,
    val modeledSoilTemperature: Double?,
    val modeledSoilMoisture: Double?,
    /** Summer examples are national and limited to irrigated suitable areas, not state rankings. */
    val broadSummerExamples: Boolean = false,
)

internal object RegionalCropSources {
    const val ICAR_RABI = "https://www.icar.gov.in/sites/default/files/2022-09/Rabi-Agro-Advisory-2021-22_0.pdf"
    const val ICAR_KHARIF = "https://www.icar.gov.in/sites/default/files/Circulars/ICAR%20En-Kharif%20Agro-Advisories%20for%20Farmers%202025.pdf"
    const val ICAR_CALENDAR = "https://www.icar.gov.in/sites/default/files/Circulars/India_BRICS_Agriculture_Report.pdf"
    const val TNAU_RICE = "https://www.agritech.tnau.ac.in/agriculture/agri_seasonandvarieties_rice.html"
    const val DES_APY = "https://data.desagri.gov.in/website/crops-report-district-level-web"
    const val GEONAMES = "https://www.geonames.org/"
}

private data class Profile(
    val rabi: List<RegionalCrop>,
    val kharif: List<RegionalCrop>,
    val tropical: List<RegionalCrop>? = null,
)

private fun crops(vararg values: RegionalCrop) = values.toList()
private val profiles: Map<String, Profile> = run {
    // The ICAR advisories identify prevalent zone crops; lists are qualitative, never ranked by acreage.
    // Group only broad agro-climatic/extension regions; individual districts and hill altitudes vary.
    val north = Profile(crops(Wheat, Mustard, Chickpea), crops(Rice, Maize, Cotton))
    val hills = Profile(crops(Wheat, Mustard, Chickpea), crops(Maize, Rice, Potato))
    val rajasthan = Profile(crops(Mustard, Wheat, Chickpea, Barley, Cumin),
        crops(Bajra, Guar, Moong, Maize, Moth, Cowpea, Groundnut, Cotton))
    val up = Profile(crops(Wheat, Mustard, Chickpea, Lentil, Peas), crops(Rice, Maize, Sugarcane, Bajra))
    val bihar = Profile(crops(Wheat, Maize, Lentil, Mustard, Chickpea), crops(Rice, Maize, Sugarcane))
    val eastern = Profile(crops(Rice, Maize, Lentil, Mustard), crops(Rice, Jute, Maize, Tur))
    val plateau = Profile(crops(Wheat, Chickpea, Lentil, Linseed, Mustard), crops(Rice, Maize, Tur, Groundnut))
    val central = Profile(crops(Wheat, Chickpea, Lentil, Mustard, Linseed), crops(Soybean, Maize, Cotton, Tur))
    val gujarat = Profile(crops(Wheat, Chickpea, Mustard, Cumin), crops(Groundnut, Cotton, Bajra, Castor, Sorghum, Maize))
    val maharashtra = Profile(crops(Sorghum, Chickpea, Wheat, Safflower, Onion),
        crops(Cotton, Soybean, Sorghum, Bajra, Tur, Sugarcane))
    val northeast1 = Profile(crops(Rice, Maize, Mustard, Lentil, Potato, Buckwheat), crops(Rice, Maize, Ginger, Turmeric))
    val northeast2 = Profile(crops(Rice, Maize, Mustard, Chickpea, Peas, Lentil), crops(Rice, Maize, Ginger, Turmeric))
    val southEast = Profile(crops(Rice, Maize, Moong, Urad, Chickpea, Groundnut, Sesame),
        crops(Rice, Cotton, Groundnut, Maize, Tur, Ragi))
    val tamil = Profile(crops(Rice, Groundnut, Urad, Moong, Maize),
        crops(Rice, Cotton, Groundnut, Moong, Urad, Sugarcane))
    val karnataka = Profile(crops(Sorghum, Chickpea, Maize, Rice, Sunflower),
        crops(Ragi, Rice, Sorghum, Groundnut, Tur, Maize))
    val kerala = Profile(emptyList(), emptyList(), crops(Rice, Coconut, Pepper, Cardamom, Cashew, Banana, Tapioca))
    val coastal = Profile(emptyList(), emptyList(), crops(Rice, Coconut, Cashew, Arecanut))
    val islands = Profile(emptyList(), emptyList(), crops(Rice, Coconut, Arecanut, Banana, Tapioca, Pepper))
    val lakshadweep = Profile(emptyList(), emptyList(), crops(Coconut))
    val ladakh = Profile(emptyList(), crops(Barley, Wheat, Peas))
    val dnh = Profile(crops(Wheat), crops(Rice, Ragi, Tur, Urad))
    mapOf(
        "rajasthan" to rajasthan, "punjab" to north, "haryana" to north, "delhi" to north,
        "chandigarh" to north, "himachal pradesh" to hills, "jammu and kashmir" to hills,
        "ladakh" to ladakh, "uttarakhand" to hills, "uttar pradesh" to up,
        "bihar" to bihar, "jharkhand" to plateau, "odisha" to plateau.copy(rabi = eastern.rabi),
        "west bengal" to eastern, "chhattisgarh" to plateau, "madhya pradesh" to central,
        "gujarat" to gujarat, "maharashtra" to maharashtra, "goa" to coastal,
        "dadra and nagar haveli and daman and diu" to dnh,
        "assam" to northeast1.copy(kharif = crops(Rice, Maize, Tea, Jute)),
        "arunachal pradesh" to northeast1, "sikkim" to northeast1.copy(kharif = crops(Maize, Cardamom, Ginger, Rice)),
        "manipur" to northeast2, "meghalaya" to northeast2, "mizoram" to northeast2,
        "nagaland" to northeast2, "tripura" to northeast2, "andhra pradesh" to southEast,
        "telangana" to southEast, "tamil nadu" to tamil, "puducherry" to tamil,
        "karnataka" to karnataka, "kerala" to kerala, "andaman and nicobar" to islands,
        "lakshadweep" to lakshadweep,
    )
}

private fun canonicalRegion(value: String): String {
    val key = value.trim().lowercase(Locale.ROOT)
        .replace("&", "and").replace(Regex("[\\s]+"), " ")
    return when (key) {
        "orissa", "ओडिशा", "उड़ीसा" -> "odisha"
        "rajasthan", "राजस्थान" -> "rajasthan"
        "tamilnadu", "தமிழ்நாடு", "तमिल नाडु", "तमिलनाडु" -> "tamil nadu"
        "jammu kashmir", "jammu and kashmir", "जम्मू और कश्मीर" -> "jammu and kashmir"
        "andaman and nicobar islands", "अंडमान और निकोबार द्वीपसमूह" -> "andaman and nicobar"
        "national capital territory of delhi", "nct of delhi", "new delhi", "दिल्ली" -> "delhi"
        "pondicherry", "पुडुचेरी" -> "puducherry"
        "dadra and nagar haveli", "daman and diu" -> "dadra and nagar haveli and daman and diu"
        "पंजाब" -> "punjab"
        "हरियाणा" -> "haryana"
        "उत्तर प्रदेश" -> "uttar pradesh"
        "मध्य प्रदेश" -> "madhya pradesh"
        "बिहार" -> "bihar"
        "महाराष्ट्र" -> "maharashtra"
        "गुजरात" -> "gujarat"
        "कर्नाटक" -> "karnataka"
        "केरल" -> "kerala"
        "आंध्र प्रदेश" -> "andhra pradesh"
        "तेलंगाना" -> "telangana"
        "पश्चिम बंगाल" -> "west bengal"
        "असम" -> "assam"
        "झारखंड" -> "jharkhand"
        "छत्तीसगढ़" -> "chhattisgarh"
        "उत्तराखंड", "uttaranchal" -> "uttarakhand"
        "हिमाचल प्रदेश" -> "himachal pradesh"
        "गोवा" -> "goa"
        "मणिपुर" -> "manipur"
        "मिजोरम" -> "mizoram"
        "नागालैंड" -> "nagaland"
        "मेघालय" -> "meghalaya"
        "त्रिपुरा" -> "tripura"
        "सिक्किम" -> "sikkim"
        "अरुणाचल प्रदेश" -> "arunachal pradesh"
        "लद्दाख" -> "ladakh"
        "चंडीगढ़" -> "chandigarh"
        "लक्षद्वीप" -> "lakshadweep"
        else -> key
    }
}

/** Only an explicit Indian town's region, or a labeled offline public-town hint from rounded GPS.
 * A foreign place with a lookalike name, no place, or an unresolved state never receives crop guesses.
 * India time is used for regional planning today even when a cached forecast is stale.
 */
internal fun regionalCropPlan(
    place: WeatherPlace?,
    snapshot: WeatherSnapshot?,
    nowMs: Long,
    approximateRegion: CropRegionHint? = null,
): RegionalCropPlan? {
    place ?: return null
    val inferred = place.isApproximateWeatherArea()
    val state = if (inferred) approximateRegion?.state ?: return null else {
        if (place.country.trim().lowercase(Locale.ROOT) !in setOf("india", "in", "भारत", "इंडिया")) return null
        place.region
    }
    val key = canonicalRegion(state)
    val profile = profiles[key] ?: return null
    val date = Instant.ofEpochMilli(nowMs).atZone(ZoneId.of("Asia/Kolkata")).toLocalDate()
    val month = date.monthValue
    val fresh = snapshot?.takeIf { sameWeatherArea(place, it.place) }
    val aged = fresh?.ageAt(nowMs)
    val current = aged?.takeIf { it.origin != WeatherOrigin.OfflineCache }?.report?.now
    val soilTemp = current?.soilTemperature6cm?.takeIf { it.isFinite() && it in -100.0..100.0 }
    val soilMoisture = current?.soilMoisture3To9cm?.takeIf { it.isFinite() && it in 0.0..1.0 }
    val evidence = when {
        fresh == null -> CropWeatherEvidence.Missing
        aged == null || aged.origin == WeatherOrigin.OfflineCache -> CropWeatherEvidence.Stale
        soilTemp == null || soilMoisture == null -> CropWeatherEvidence.Incomplete
        else -> CropWeatherEvidence.Available
    }

    val tamil = key in setOf("tamil nadu", "puducherry")
    val season: RegionalSeason
    val list: List<RegionalCrop>
    val summer = !tamil && profile.tropical == null && month in 4..5
    when {
        profile.tropical != null -> { season = RegionalSeason.Tropical; list = profile.tropical }
        tamil && month in 4..7 -> {
            season = RegionalSeason.TamilKar
            list = crops(RegionalCrop.Rice, RegionalCrop.Groundnut)
        }
        tamil && month in 8..11 -> { season = RegionalSeason.TamilSamba; list = profile.kharif }
        tamil -> { season = RegionalSeason.TamilNavarai; list = profile.rabi }
        key == "ladakh" && month !in 5..9 -> { season = RegionalSeason.Rabi; list = emptyList() }
        key == "ladakh" -> { season = RegionalSeason.Kharif; list = profile.kharif }
        summer -> {
            season = RegionalSeason.Zaid
            list = crops(RegionalCrop.Moong, RegionalCrop.Watermelon, RegionalCrop.Muskmelon, RegionalCrop.Cucumber)
        }
        month in 6..9 -> { season = RegionalSeason.Kharif; list = profile.kharif }
        else -> { season = RegionalSeason.Rabi; list = profile.rabi }
    }
    return RegionalCropPlan(
        region = if (inferred) approximateRegion!!.label else place.region,
        source = if (inferred) CropRegionSource.ApproximatePublicTown else CropRegionSource.SelectedTown,
        season = season, date = date, crops = list, evidence = evidence,
        modeledSoilTemperature = soilTemp, modeledSoilMoisture = soilMoisture,
        broadSummerExamples = summer && key != "ladakh",
    )
}
