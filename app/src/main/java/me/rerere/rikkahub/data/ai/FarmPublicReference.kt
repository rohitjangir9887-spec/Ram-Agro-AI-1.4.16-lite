package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Only an exact, locally enumerated *public* scientific name may reach the GBIF taxonomy endpoint. */
internal object FarmPublicReference {
    private val names = listOf("Agave americana", "Agave angustifolia", "Aloe vera", "Triticum aestivum", "Oryza sativa",
        "Zea mays", "Solanum lycopersicum", "Solanum tuberosum", "Brassica juncea", "Cicer arietinum", "Allium sativum",
        "Allium cepa", "Gossypium hirsutum", "Vigna radiata", "Vigna mungo", "Hordeum vulgare", "Sorghum bicolor",
        "Pennisetum glaucum", "Mangifera indica", "Citrus limon", "Psidium guajava", "Azadirachta indica", "Carica papaya",
        "Capsicum annuum", "Solanum melongena", "Cucumis sativus", "Citrullus lanatus", "Arachis hypogaea", "Glycine max",
        "Saccharum officinarum", "Cajanus cajan", "Linum usitatissimum", "Sesamum indicum", "Foeniculum vulgare",
        "Coriandrum sativum", "Moringa oleifera", "Hibiscus rosa-sinensis", "Ficus religiosa", "Ocimum tenuiflorum")
    fun publicNameInAnswer(answer: String): String? = names.filter { name ->
        Regex("(?<![A-Za-z-])" + Regex.escape(name) + "(?![A-Za-z-])", RegexOption.IGNORE_CASE).containsMatchIn(answer)
    }.singleOrNull() // Multiple candidates are ambiguous. Never infer an identity from OCR or free-form text.

    private fun encoded(text: String) = URLEncoder.encode(text, "UTF-8")
    internal fun endpoint(name: String): String? = name.takeIf { it in names }?.let {
        "https://api.gbif.org/v2/species/match?scientificName=" + encoded(it) + "&kingdom=Plantae"
    }
    internal fun exactTaxonKey(name: String, raw: String): String? = runCatching {
        val root = Json.parseToJsonElement(raw).jsonObject
        val usage = root.getValue("usage").jsonObject
        val diagnostics = root.getValue("diagnostics").jsonObject
        require(diagnostics.getValue("matchType").jsonPrimitive.content == "EXACT")
        require(usage.getValue("canonicalName").jsonPrimitive.content == name)
        require(root.getValue("classification").jsonArray.any {
            val item = it.jsonObject
            item["rank"]?.jsonPrimitive?.contentOrNull == "KINGDOM" && item["name"]?.jsonPrimitive?.contentOrNull == "Plantae"
        })
        usage.getValue("key").jsonPrimitive.content.takeIf { it.matches(Regex("[0-9]{1,20}")) }
    }.getOrNull()

    private val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(6, TimeUnit.SECONDS).build() }
    private suspend fun lookup(name: String): String? = suspendCancellableCoroutine { continuation ->
        val url = endpoint(name)
        if (url == null) { continuation.resume(null); return@suspendCancellableCoroutine }
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", "RamAgroAI/1.4 plant-name-reference").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resume(null) }
            override fun onResponse(call: Call, response: Response) {
                val key = runCatching { response.use {
                    if (!it.isSuccessful || it.body.contentLength() > 65536L || it.body.source().request(65537L)) null
                    else exactTaxonKey(name, it.body.source().readUtf8())
                } }.getOrNull()
                if (continuation.isActive) continuation.resume(key)
            }
        })
    }
    internal data class PublicPhoto(val thumbnail: String, val source: String, val author: String, val license: String)
    private fun commonsEndpoint(name: String): String? = name.takeIf { it in names }?.let {
        "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=4&gsrsearch=" +
            encoded("$it filetype:bitmap") + "&prop=imageinfo&iiprop=url%7Cmime%7Cextmetadata&iiurlwidth=640&format=json"
    }
    private fun safePhotoUrl(raw: String, source: Boolean): String? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (source) {
            if (url.host != "commons.wikimedia.org" || !url.encodedPath.startsWith("/wiki/File:")) return null
        } else {
            if (url.host !in setOf("upload.wikimedia.org", "thumb.wikimedia.org") ||
                !url.encodedPath.startsWith("/wikipedia/commons/")) return null
        }
        return url.newBuilder().query(null).fragment(null).build().toString()
    }
    internal fun exactCommonsPhoto(name: String, raw: String): PublicPhoto? = runCatching {
        if (name !in names) return null
        val pages = Json.parseToJsonElement(raw).jsonObject.getValue("query").jsonObject.getValue("pages").jsonObject
        pages.values.firstNotNullOfOrNull { element ->
            runCatching {
                val page = element.jsonObject
                val title = page.getValue("title").jsonPrimitive.content
                require(Regex("(?<![A-Za-z-])" + Regex.escape(name) + "(?![A-Za-z-])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(title.replace('_', ' ')))
                val image = page.getValue("imageinfo").jsonArray.first().jsonObject
                require(image.getValue("mime").jsonPrimitive.content in setOf("image/jpeg", "image/png"))
                val meta = image.getValue("extmetadata").jsonObject
                fun field(key: String) = meta.getValue(key).jsonObject.getValue("value").jsonPrimitive.content
                val license = field("LicenseShortName").takeIf {
                    it.matches(Regex("""CC BY(?:-SA)? [1-4]\.0|CC0 1\.0|Public domain|PDM 1\.0""", RegexOption.IGNORE_CASE))
                } ?: error("Unknown license")
                val author = Jsoup.parse(field("Artist")).text().trim().take(200)
                    .takeIf { it.isNotBlank() && !it.equals("unknown", true) && it.none { ch -> ch.isISOControl() } && !it.contains("://") } ?: error("No author")
                PublicPhoto(
                    safePhotoUrl(image.getValue("thumburl").jsonPrimitive.content, false) ?: error("Invalid thumbnail"),
                    safePhotoUrl(image.getValue("descriptionurl").jsonPrimitive.content, true) ?: error("Invalid source"),
                    author.map { ch -> if (ch in listOf('\\', '[', ']', '(', ')', '*', '_', '<', '>', '`')) "\\$ch" else ch.toString() }.joinToString(""), license,
                )
            }.getOrNull()
        }
    }.getOrNull()
    private suspend fun lookupPhoto(name: String): PublicPhoto? = suspendCancellableCoroutine { continuation ->
        val url = commonsEndpoint(name)
        if (url == null) { continuation.resume(null); return@suspendCancellableCoroutine }
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", "RamAgroAI/1.4 plant-name-reference").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resume(null) }
            override fun onResponse(call: Call, response: Response) {
                val photo = runCatching { response.use {
                    if (!it.isSuccessful || it.body.contentLength() > 262144L || it.body.source().request(262145L)) null
                    else exactCommonsPhoto(name, it.body.source().readUtf8())
                } }.getOrNull()
                if (continuation.isActive) continuation.resume(photo)
            }
        })
    }
    /** Render only a fixed query, after the actual image answer has already been displayed. */
    suspend fun fromAnswer(answer: String, hindi: Boolean): String? {
        val name = publicNameInAnswer(answer) ?: return null
        val key = lookup(name)
        return render(name, key, hindi, if (key != null) lookupPhoto(name) else null)
    }
    internal fun render(name: String, key: String?, hindi: Boolean, photo: PublicPhoto? = null): String? {
        if (endpoint(name) == null) return null
        val query = encoded("$name plant information")
        val source = key?.takeIf { it.matches(Regex("[0-9]{1,20}")) }?.let { "[GBIF](https://www.gbif.org/species/$it)" }
        val status = if (hindi) {
            if (source != null) "जीववैज्ञानिक नाम का रिकॉर्ड मिला: $source। यह तस्वीर की पहचान या रोग की पुष्टि नहीं है।"
            else "जीववैज्ञानिक नाम का ऑनलाइन रिकॉर्ड अभी सत्यापित नहीं हुआ।"
        } else {
            if (source != null) "Taxonomic name record found: $source. This does not confirm the photo identification or disease."
            else "The online taxonomic record could not be verified now."
        }
        val preview = if (source != null && photo != null) {
            val label = if (hindi) "सार्वजनिक संदर्भ फोटो (पहचान की पुष्टि नहीं)" else "Public reference photo (not confirmation)"
            "\n\n![$name](${photo.thumbnail})\n$label · [Wikimedia Commons](${photo.source}) · ${photo.author} · ${photo.license}"
        } else ""
        return "\n\n**$name** — $status\n[Google](https://www.google.com/search?q=$query) · [Google Images](https://www.google.com/search?q=$query&tbm=isch)$preview"
    }
}
