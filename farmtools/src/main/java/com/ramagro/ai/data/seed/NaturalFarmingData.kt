package com.ramagro.ai.data.seed

/** Named educational topics backed by the cited ICAR training reports, not fixed doses or prescriptions. */
internal enum class NaturalKind { LIQUID, SEED, SOIL, MULCH, PEST }
/** Fixed, independently licensed educational photos; never derived from farmer photos or queries. */
internal data class NaturalReferencePhoto(
    val titleHi: String, val titleEn: String, val author: String, val license: String,
    val source: String, val image: String, val licenseUrl: String,
)
/** Fixed browser-only destinations: published manual figures are not free-to-embed photo assets. */
internal data class NaturalManualFigure(val titleHi: String, val titleEn: String, val pdfPage: Int) {
    val url: String get() = "https://www.niti.gov.in/sites/default/files/2026-03/Training-Manual-English.pdf#page=$pdfPage"
}
internal data class NaturalTopic(val hi: String, val en: String, val detailHi: String, val detailEn: String, val source: String, val kind: NaturalKind,
    val photo: NaturalReferencePhoto? = null, val manualFigures: List<NaturalManualFigure> = emptyList()) {
    // Farmer-facing draft: do not put raw source URLs or hidden prompt instructions into the chat bubble.
    // The fixed official references and safety guidance remain visible on the detail page.
    fun question(english: Boolean): String = if (english)
        "How can I use $en safely for my crop? Please ask about my crop and local conditions first."
    else "मेरी फसल में $hi का सुरक्षित उपयोग कैसे करें? पहले फसल और स्थानीय स्थिति पूछें।"
}
internal object NaturalFarmingData {
    private const val TRAINING = "https://icar.gov.in/en/icar-kvk-ccari-organises-two-day-natural-farming-training-cum-demonstration"
    private const val BOTANICAL = "https://www.icar.gov.in/en/skill-development-programme-natural-farming-kvk-crida-farm"
    private const val SOIL = "https://icar.gov.in/en/icar-dfr-organizes-khet-bachao-abhiyan-nimdari-village-pune"
    const val PORTAL = "https://naturalfarming.dac.gov.in/"
    const val TRAINING_TOOLKIT = "https://www.niti.gov.in/node/2214"
    private val MULCH_PHOTO = NaturalReferencePhoto(
        "मक्का के साथ राई के पुआल का आच्छादन (दक्षिण अफ्रीका)",
        "Rye-straw mulch after planting maize (South Africa)", "Alandmanson", "CC BY 4.0",
        "https://commons.wikimedia.org/wiki/File:Stooling_rye_straw_as_cover_after_planting_maize.jpg",
        "https://upload.wikimedia.org/wikipedia/commons/a/af/Stooling_rye_straw_as_cover_after_planting_maize.jpg",
        "https://creativecommons.org/licenses/by/4.0",
    )
    private val VERMICOMPOST_PHOTO = NaturalReferencePhoto(
        "वर्मीकम्पोस्ट का उदाहरण", "Vermicompost example", "Surya Prakash.S.A.", "CC BY-SA 3.0",
        "https://commons.wikimedia.org/wiki/File:Vermicompost.jpg",
        "https://upload.wikimedia.org/wikipedia/commons/e/e2/Vermicompost.jpg",
        "https://creativecommons.org/licenses/by-sa/3.0",
    )
    private val NEEM_PHOTO = NaturalReferencePhoto(
        "नीम की पत्तियाँ (तमिलनाडु); तैयार जैव-आदान नहीं",
        "Neem leaves (Tamil Nadu); not a finished formulation", "Miekks", "CC BY-SA 4.0",
        "https://commons.wikimedia.org/wiki/File:Neem_Leaves.jpg",
        "https://upload.wikimedia.org/wikipedia/commons/f/fb/Neem_Leaves.jpg",
        "https://creativecommons.org/licenses/by-sa/4.0",
    )
    val TOPICS = listOf(
        NaturalTopic("जीवामृत", "Jeevamrit", "तरल जैव-आदान के उपयोग पर प्रशिक्षण; मिट्टी के स्थानीय परीक्षण व फसल की अवस्था के अनुसार विकल्प समझें।", "Training topic for liquid biological inputs; consider local soil testing and crop stage.", TRAINING, NaturalKind.LIQUID,
            manualFigures = listOf(NaturalManualFigure("जीवामृत का प्रयोग", "Using Jeevamrit", 81), NaturalManualFigure("जीवामृत टैंक", "Jeevamrit tanks", 97))),
        NaturalTopic("बीजामृत", "Beejamrit", "बीज उपचार से संबंधित प्रशिक्षण; बीज व फसल के अनुकूल तरीका स्थानीय विशेषज्ञ से जाँचें।", "Seed-treatment training; confirm crop- and seed-specific practice with a local expert.", TRAINING, NaturalKind.SEED,
            manualFigures = listOf(NaturalManualFigure("बीजामृत की तैयारी", "Beejamrit preparation", 79))),
        NaturalTopic("घनजीवामृत", "Ghanjeevamrit", "ठोस जैव-आदान का प्रशिक्षण; मिट्टी, फसल और स्थानीय परिस्थितियों के अनुसार पुष्टि करें।", "Training on solid biological inputs; confirm use for local soil, crop and conditions.", TRAINING, NaturalKind.SOIL,
            manualFigures = listOf(NaturalManualFigure("घनजीवामृत का प्रशिक्षण", "Ghanjeevamrit training", 83))),
        NaturalTopic("आच्छादन · मल्चिंग", "Mulching", "खेत की सतह पर आच्छादन और नमी संरक्षण की व्यावहारिक पद्धति।", "Practical training on surface cover and moisture conservation.", SOIL, NaturalKind.MULCH, MULCH_PHOTO),
        NaturalTopic("वर्मीकम्पोस्ट", "Vermicompost", "मिट्टी के पोषण के वैकल्पिक स्रोत पर किसान मार्गदर्शन।", "Alternative soil-nutrient source discussed by ICAR scientists.", SOIL, NaturalKind.SOIL, VERMICOMPOST_PHOTO),
        NaturalTopic("नीम आधारित जैव-आदान", "Neem-based formulations", "कीट प्रबंधन से संबंधित प्रशिक्षण विषय; उपयोग से पहले विशेषज्ञ से पुष्टि करें।", "Pest management topic, not a treatment prescription. Verify local advice.", SOIL, NaturalKind.PEST, NEEM_PHOTO),
        NaturalTopic("दशपर्णी अर्क", "Dashaparni extract", "ICAR के प्राकृतिक खेती प्रशिक्षण में प्रदर्शित विषय।", "Botanical topic demonstrated in ICAR natural farming training.", BOTANICAL, NaturalKind.PEST,
            manualFigures = listOf(NaturalManualFigure("दशपर्णी अर्क की सामग्री", "Dashaparni extract ingredients", 89))),
        NaturalTopic("ब्रह्मास्त्र / अग्निअस्त्र", "Brahmastra / Agniastra", "प्रशिक्षण में शामिल वनस्पति विषय। कोई मिश्रण या खुराक यहाँ निर्धारित नहीं है।", "Botanical training topics; no mixture, dose or efficacy claim is prescribed here.", BOTANICAL, NaturalKind.PEST,
            manualFigures = listOf(NaturalManualFigure("ब्रह्मास्त्र की तैयारी", "Brahmastra preparation", 85), NaturalManualFigure("अग्निअस्त्र की सामग्री", "Agniastra ingredients", 88)))
    )
}
