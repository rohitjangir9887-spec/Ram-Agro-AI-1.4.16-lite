package com.ramagro.ai.data.seed

/** Named educational topics backed by the cited ICAR training reports, not fixed doses or prescriptions. */
internal enum class NaturalKind { LIQUID, SEED, SOIL, MULCH, PEST }
internal data class NaturalTopic(val hi: String, val en: String, val detailHi: String, val detailEn: String, val source: String, val kind: NaturalKind) {
    fun question(english: Boolean): String = if (english)
        "Explain $en for my crop, using this ICAR training reference: $source. Ask for crop and field conditions. Do not invent a recipe, dose or guaranteed efficacy."
    else "मेरी फसल के लिए $hi के बारे में बताइए। ICAR प्रशिक्षण संदर्भ: $source। फसल और खेत की स्थिति पूछें। बिना पुष्टि विधि, खुराक या लाभ का दावा न करें।"
}
internal object NaturalFarmingData {
    private const val TRAINING = "https://icar.gov.in/en/icar-kvk-ccari-organises-two-day-natural-farming-training-cum-demonstration"
    private const val BOTANICAL = "https://www.icar.gov.in/en/skill-development-programme-natural-farming-kvk-crida-farm"
    private const val SOIL = "https://icar.gov.in/en/icar-dfr-organizes-khet-bachao-abhiyan-nimdari-village-pune"
    const val PORTAL = "https://naturalfarming.dac.gov.in/"
    const val TRAINING_TOOLKIT = "https://www.niti.gov.in/node/2214"
    val TOPICS = listOf(
        NaturalTopic("जीवामृत", "Jeevamrit", "तरल जैव-आदान के उपयोग पर प्रशिक्षण; मिट्टी के स्थानीय परीक्षण व फसल की अवस्था के अनुसार विकल्प समझें।", "Training topic for liquid biological inputs; consider local soil testing and crop stage.", TRAINING, NaturalKind.LIQUID),
        NaturalTopic("बीजामृत", "Beejamrit", "बीज उपचार से संबंधित प्रशिक्षण; बीज व फसल के अनुकूल तरीका स्थानीय विशेषज्ञ से जाँचें।", "Seed-treatment training; confirm crop- and seed-specific practice with a local expert.", TRAINING, NaturalKind.SEED),
        NaturalTopic("घनजीवामृत", "Ghanjeevamrit", "ठोस जैव-आदान का प्रशिक्षण; मिट्टी, फसल और स्थानीय परिस्थितियों के अनुसार पुष्टि करें।", "Training on solid biological inputs; confirm use for local soil, crop and conditions.", TRAINING, NaturalKind.SOIL),
        NaturalTopic("आच्छादन · मल्चिंग", "Mulching", "खेत की सतह पर आच्छादन और नमी संरक्षण की व्यावहारिक पद्धति।", "Practical training on surface cover and moisture conservation.", SOIL, NaturalKind.MULCH),
        NaturalTopic("वर्मीकम्पोस्ट", "Vermicompost", "मिट्टी के पोषण के वैकल्पिक स्रोत पर किसान मार्गदर्शन।", "Alternative soil-nutrient source discussed by ICAR scientists.", SOIL, NaturalKind.SOIL),
        NaturalTopic("नीम आधारित जैव-आदान", "Neem-based formulations", "कीट प्रबंधन से संबंधित प्रशिक्षण विषय; उपयोग से पहले विशेषज्ञ से पुष्टि करें।", "Pest management topic, not a treatment prescription. Verify local advice.", SOIL, NaturalKind.PEST),
        NaturalTopic("दशपर्णी अर्क", "Dashaparni extract", "ICAR के प्राकृतिक खेती प्रशिक्षण में प्रदर्शित विषय।", "Botanical topic demonstrated in ICAR natural farming training.", BOTANICAL, NaturalKind.PEST),
        NaturalTopic("ब्रह्मास्त्र / अग्निअस्त्र", "Brahmastra / Agniastra", "प्रशिक्षण में शामिल वनस्पति विषय। कोई मिश्रण या खुराक यहाँ निर्धारित नहीं है।", "Botanical training topics; no mixture, dose or efficacy claim is prescribed here.", BOTANICAL, NaturalKind.PEST)
    )
}
