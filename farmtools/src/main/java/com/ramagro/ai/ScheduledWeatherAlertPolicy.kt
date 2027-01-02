package com.ramagro.ai

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Only regional model fields, never private coordinates, labels or field records. */
data class ScheduledWeatherModel(
    val fetchedAtMs: Long,
    val modelAtMs: Long,
    val date: LocalDate,
    val temperatureC: Double?,
    val gustKmh: Double?,
    val nextSixHourRainMm: Double?,
    val nextSixHourRainChance: Int?,
    val dailyEt0Mm: Double?,
    val nextSixHourMinC: Double?,
    val nextSixHourMaxC: Double?,
)
enum class FarmWeatherAlertCategory(val key: String, val en: String, val hi: String) {
    Rain("rain", "Heavy rain", "भारी बारिश"), ExpectedRain("expected_rain", "Expected rainfall", "बारिश की संभावना"), Wind("wind", "Strong wind", "तेज़ हवा"),
    Heat("heatwave", "Heat", "अत्यधिक गर्मी"), Cold("cold", "Cold", "ठंड"),
    Frost("frost", "Frost risk", "पाला जोखिम"), Irrigation("irrigation", "Irrigation check", "सिंचाई जाँच"),
    Spray("spray", "Spraying risk", "छिड़काव जोखिम"), CropStress("crop_weather", "Weather stress review", "मौसम से फसल पर असर")
}
internal data class ScheduledWeatherNotice(val category: FarmWeatherAlertCategory, val detailEn: String, val detailHi: String)
internal object ScheduledWeatherAlertPolicy {
    val ist = ZoneId.of("Asia/Kolkata")
    fun current(model: ScheduledWeatherModel, now: Long): Boolean =
        model.fetchedAtMs in (now - 15 * 60_000L + 1)..now &&
            model.modelAtMs in (now - 2 * 60 * 60_000L)..(now + 30 * 60_000L) &&
            model.date == Instant.ofEpochMilli(now).atZone(ist).toLocalDate()
    fun quiet(now: Long, enabled: Boolean): Boolean = enabled && Instant.ofEpochMilli(now).atZone(ist).hour.let { it >= 22 || it < 6 }
    fun notices(m: ScheduledWeatherModel, now: Long, enabled: Set<FarmWeatherAlertCategory>): List<ScheduledWeatherNotice> {
        if (!current(m, now)) return emptyList()
        val max = listOfNotNull(m.temperatureC, m.nextSixHourMaxC).filter { it.isFinite() }.maxOrNull()
        val min = listOfNotNull(m.temperatureC, m.nextSixHourMinC).filter { it.isFinite() }.minOrNull()
        val rain = m.nextSixHourRainMm?.takeIf { it.isFinite() && it >= 0 }
        val gust = m.gustKmh?.takeIf { it.isFinite() && it >= 0 }
        val probability = m.nextSixHourRainChance?.takeIf { it in 0..100 }
        val et0 = m.dailyEt0Mm?.takeIf { it.isFinite() && it >= 0 }
        return buildList {
            fun add(category: FarmWeatherAlertCategory, en: String, hi: String) {
                if (category in enabled) this.add(ScheduledWeatherNotice(category, en, hi))
            }
            if (rain != null && rain >= 25 && FarmWeatherAlertCategory.Rain in enabled)
                add(FarmWeatherAlertCategory.Rain, "High rainfall estimated in next 6 hours. Check drainage.", "अगले 6 घंटों में तेज़ बारिश का अनुमान। जल निकास जाँचें।")
            else if ((probability != null && probability >= 60) || (rain != null && rain >= 1))
                add(FarmWeatherAlertCategory.ExpectedRain, "Rain is estimated within the next 6 hours. Check soil moisture before irrigating.", "अगले 6 घंटों में बारिश की संभावना है। सिंचाई से पहले खेत की नमी जाँचें।")
            if (gust != null && gust >= 50) add(FarmWeatherAlertCategory.Wind, "Strong gusts estimated. Secure loose equipment.", "तेज़ झोंकों का अनुमान। खुले उपकरण सुरक्षित करें।")
            if (max != null && max >= 40) add(FarmWeatherAlertCategory.Heat, "High temperature estimated. Avoid midday field work; check crop moisture.", "अधिक तापमान का अनुमान। दोपहर में खेत कार्य टालें; नमी जाँचें।")
            if (min != null && min <= 3) add(FarmWeatherAlertCategory.Frost, "Low regional air temperature suggests frost risk; field frost is not confirmed.", "कम क्षेत्रीय वायु तापमान से पाले का जोखिम है; खेत में पाला निश्चित नहीं।")
            else if (min != null && min <= 5) add(FarmWeatherAlertCategory.Cold, "Cold conditions estimated. Check sensitive crops.", "ठंड का अनुमान। संवेदनशील फसलें जाँचें।")
            if (et0 != null && et0 >= 4 && rain != null && rain < 1 && probability != null && probability < 30)
                add(FarmWeatherAlertCategory.Irrigation, "Model reference evaporation is elevated and little rain is estimated. Check soil moisture; no irrigation amount prescribed.", "संदर्भ वाष्पोत्सर्जन अधिक और बारिश कम अनुमानित है। मिट्टी की नमी जाँचें; सिंचाई मात्रा निर्धारित नहीं है।")
            if ((gust != null && gust >= 30) || (probability != null && probability >= 60) || (rain != null && rain >= 1))
                add(FarmWeatherAlertCategory.Spray, "Rain or wind may make spraying unsuitable. Follow product label and local conditions.", "बारिश या हवा छिड़काव के लिए अनुपयुक्त हो सकती है। उत्पाद लेबल और स्थानीय परिस्थिति जाँचें।")
            // A fallback crop-weather check, not a disease prediction. Avoid a duplicate
            // notification when the more specific extreme heat/frost/rain category is enabled.
            val heatRisk = max != null && max >= 40 && FarmWeatherAlertCategory.Heat !in enabled
            val frostRisk = min != null && min <= 3 && FarmWeatherAlertCategory.Frost !in enabled
            val excessRain = rain != null && rain >= 25 && FarmWeatherAlertCategory.Rain !in enabled &&
                FarmWeatherAlertCategory.ExpectedRain !in enabled
            if (heatRisk || frostRisk || excessRain)
                add(FarmWeatherAlertCategory.CropStress, "Regional extreme weather may stress crops; inspect the actual field. No disease or damage confirmed.", "क्षेत्रीय चरम मौसम से फसल प्रभावित हो सकती है; खेत में जाँच करें। रोग या नुकसान की पुष्टि नहीं है।")
        }
    }
    fun key(publicId: String, warning: String, day: LocalDate) = "wx_pub_${publicId}_${warning}_$day"
    fun legacy(index: Int, warning: String, day: LocalDate) = "wx_${index}_${warning}_$day"
}

data class ScheduledWeatherAlertState(val publicTownId: String?, val generation: String?, val categories: Set<FarmWeatherAlertCategory>, val quiet: Boolean) {
    fun active(town: String?, revision: String?): Boolean = town != null && revision != null && publicTownId == town && generation == revision
}
