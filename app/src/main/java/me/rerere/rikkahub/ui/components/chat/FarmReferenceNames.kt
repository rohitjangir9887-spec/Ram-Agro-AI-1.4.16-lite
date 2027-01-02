package me.rerere.rikkahub.ui.components.chat

/** UI aliases only. Queries still use the exact public scientific allowlist. */
private val farmerNames = mapOf(
    "Cynodon dactylon" to ("दूब घास / दुर्वा" to "Bermuda grass"),
    "Triticum aestivum" to ("गेहूँ" to "Wheat"),
    "Oryza sativa" to ("धान" to "Rice"),
    "Zea mays" to ("मक्का" to "Maize"),
    "Brassica juncea" to ("सरसों" to "Indian mustard"),
    "Cicer arietinum" to ("चना" to "Chickpea"),
    "Solanum lycopersicum" to ("टमाटर" to "Tomato"),
    "Solanum tuberosum" to ("आलू" to "Potato"),
    "Allium sativum" to ("लहसुन" to "Garlic"),
    "Allium cepa" to ("प्याज" to "Onion"),
    "Gossypium hirsutum" to ("कपास" to "Cotton"),
    "Vigna radiata" to ("मूँग" to "Mung bean"),
    "Vigna mungo" to ("उड़द" to "Black gram"),
    "Hordeum vulgare" to ("जौ" to "Barley"),
    "Sorghum bicolor" to ("ज्वार" to "Sorghum"),
    "Pennisetum glaucum" to ("बाजरा" to "Pearl millet"),
    "Mangifera indica" to ("आम" to "Mango"),
    "Citrus limon" to ("नींबू" to "Lemon"),
    "Psidium guajava" to ("अमरूद" to "Guava"),
    "Azadirachta indica" to ("नीम" to "Neem"),
    "Carica papaya" to ("पपीता" to "Papaya"),
    "Capsicum annuum" to ("मिर्च" to "Pepper"),
    "Solanum melongena" to ("बैंगन" to "Eggplant"),
    "Cucumis sativus" to ("खीरा" to "Cucumber"),
    "Citrullus lanatus" to ("तरबूज" to "Watermelon"),
    "Arachis hypogaea" to ("मूंगफली" to "Groundnut"),
    "Glycine max" to ("सोयाबीन" to "Soybean"),
    "Saccharum officinarum" to ("गन्ना" to "Sugarcane"),
    "Cajanus cajan" to ("अरहर" to "Pigeon pea"),
    "Linum usitatissimum" to ("अलसी" to "Flax"),
    "Sesamum indicum" to ("तिल" to "Sesame"),
    "Foeniculum vulgare" to ("सौंफ" to "Fennel"),
    "Coriandrum sativum" to ("धनिया" to "Coriander"),
    "Moringa oleifera" to ("सहजन" to "Drumstick tree"),
    "Hibiscus rosa-sinensis" to ("गुड़हल" to "Hibiscus"),
    "Ficus religiosa" to ("पीपल" to "Sacred fig"),
    "Ocimum tenuiflorum" to ("तुलसी" to "Holy basil"),
    "Aloe vera" to ("घृतकुमारी" to "Aloe vera"),
    "Agave americana" to ("अमेरिकी अगेव" to "Century plant"),
    "Agave angustifolia" to ("संकरी पत्ती वाला अगेव" to "Caribbean agave")
)

internal fun referenceLabel(name: String, hi: Boolean): String {
    val pair = farmerNames[name] ?: return name
    val common = if (hi) pair.first else pair.second
    return if (common == name) name else "$common · $name"
}
