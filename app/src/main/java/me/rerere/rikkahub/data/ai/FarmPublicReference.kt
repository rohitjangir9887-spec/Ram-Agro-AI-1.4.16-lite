package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

/** Only an exact, locally enumerated public scientific name may reach public taxonomy/media endpoints. */
internal object FarmPublicReference {
    private val plantNames = listOf("Agave americana", "Agave angustifolia", "Aloe vera", "Triticum aestivum", "Oryza sativa",
        "Zea mays", "Solanum lycopersicum", "Solanum tuberosum", "Brassica juncea", "Cicer arietinum", "Allium sativum",
        "Allium cepa", "Gossypium hirsutum", "Vigna radiata", "Vigna mungo", "Hordeum vulgare", "Sorghum bicolor",
        "Pennisetum glaucum", "Mangifera indica", "Citrus limon", "Psidium guajava", "Azadirachta indica", "Carica papaya",
        "Capsicum annuum", "Solanum melongena", "Cucumis sativus", "Citrullus lanatus", "Arachis hypogaea", "Glycine max",
        "Saccharum officinarum", "Cajanus cajan", "Linum usitatissimum", "Sesamum indicum", "Foeniculum vulgare",
        "Coriandrum sativum", "Moringa oleifera", "Hibiscus rosa-sinensis", "Ficus religiosa", "Ocimum tenuiflorum", "Cynodon dactylon")
    private val pestNames = listOf("Spodoptera frugiperda", "Helicoverpa armigera", "Spodoptera litura",
        "Bemisia tabaci", "Aphis gossypii", "Myzus persicae", "Thrips tabaci", "Leucinodes orbonalis",
        "Plutella xylostella", "Nilaparvata lugens", "Bactrocera dorsalis", "Tetranychus urticae",
        "Locusta migratoria", "Schistocerca gregaria", "Pectinophora gossypiella")
    private val pathogenNames = listOf("Puccinia striiformis", "Puccinia triticina", "Alternaria solani",
        "Fusarium oxysporum", "Botrytis cinerea", "Ustilago maydis", "Colletotrichum gloeosporioides",
        "Magnaporthe oryzae")
    private val kingdoms = plantNames.associateWith { "Plantae" } +
        pestNames.associateWith { "Animalia" } + pathogenNames.associateWith { "Fungi" }
    private val names = kingdoms.keys
    internal fun supportedNames(): List<String> = names.sorted()
    fun publicNamesInAnswer(answer: String): List<String> = names.filter { name ->
        Regex("(?<![\\p{L}\\p{M}-])" + Regex.escape(name) + "(?![\\p{L}\\p{M}-])", RegexOption.IGNORE_CASE).containsMatchIn(answer)
    }
    fun publicNameInAnswer(answer: String): String? = publicNamesInAnswer(answer).singleOrNull() // Multiple candidates are ambiguous.

    private fun encoded(text: String) = URLEncoder.encode(text, "UTF-8")
    internal fun endpoint(name: String): String? = kingdoms[name]?.let { kingdom ->
        "https://api.gbif.org/v2/species/match?scientificName=" + encoded(name) + "&kingdom=" + kingdom
    }
    internal fun exactTaxonKey(name: String, raw: String): String? = runCatching {
        val kingdom = kingdoms[name] ?: return null
        val root = Json.parseToJsonElement(raw).jsonObject
        val usage = root.getValue("usage").jsonObject
        val diagnostics = root.getValue("diagnostics").jsonObject
        require(diagnostics.getValue("matchType").jsonPrimitive.content == "EXACT")
        require(usage.getValue("canonicalName").jsonPrimitive.content == name)
        require(root.getValue("classification").jsonArray.any {
            val item = it.jsonObject
            item["rank"]?.jsonPrimitive?.contentOrNull == "KINGDOM" && item["name"]?.jsonPrimitive?.contentOrNull == kingdom
        })
        usage.getValue("key").jsonPrimitive.content.takeIf { it.matches(Regex("[0-9]{1,20}")) }
    }.getOrNull()

    private const val USER_AGENT = "RamAgroAI/1.4 (https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite; public-name-reference)"
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(6, TimeUnit.SECONDS).build() }
    private suspend fun lookup(name: String): String? = suspendCancellableCoroutine { continuation ->
        val url = endpoint(name)
        if (url == null) { continuation.resume(null); return@suspendCancellableCoroutine }
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", USER_AGENT).build())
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
    internal data class PublicPhoto(val thumbnail: String, val source: String, val author: String, val license: String, val credit: String? = null, val title: String = "")
    internal fun commonsEndpoint(name: String): String? = name.takeIf { it in names }?.let {
        "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=18&gsrsearch=" +
            encoded("$it filetype:bitmap") + COMMONS_IMAGE_PROPERTIES
    }
    // Search may be busy; query the public taxon's exact Commons category first.
    // Keep the same strict title, license, author, source and MIME validation for both routes.
    internal fun commonsCategoryEndpoint(name: String): String? = name.takeIf { it in names }?.let {
        "https://commons.wikimedia.org/w/api.php?action=query&generator=categorymembers&gcmtitle=" +
            encoded("Category:$it") + "&gcmnamespace=6&gcmtype=file&gcmlimit=18" + COMMONS_IMAGE_PROPERTIES
    }
    private const val COMMONS_IMAGE_PROPERTIES =
        "&prop=imageinfo&iiprop=url%7Cmime%7Cextmetadata&iiextmetadatafilter=LicenseShortName%7CArtist%7CCredit&iiurlwidth=640&format=json&maxlag=5"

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
    private fun markdownPlain(text: String): String = text.map { ch ->
        if (ch in listOf('\\', '[', ']', '(', ')', '*', '_', '<', '>', '`')) "\\$ch" else ch.toString()
    }.joinToString("")
    internal fun licenseUrl(license: String): String? {
        if (license.equals("CC0 1.0", true)) return "https://creativecommons.org/publicdomain/zero/1.0/"
        if (license.equals("PDM 1.0", true)) return "https://creativecommons.org/publicdomain/mark/1.0/"
        val cc = Regex("""CC (BY(?:-SA)?) ([1-4]\.0)""", RegexOption.IGNORE_CASE).matchEntire(license) ?: return null
        return "https://creativecommons.org/licenses/${cc.groupValues[1].lowercase(java.util.Locale.ROOT)}/${cc.groupValues[2]}/"
    }
    internal fun exactCommonsPhotos(name: String, raw: String): List<PublicPhoto> = runCatching {
        if (name !in names) return emptyList()
        val pages = Json.parseToJsonElement(raw).jsonObject.getValue("query").jsonObject.getValue("pages").jsonObject
        pages.values.mapNotNull { element ->
            runCatching {
                val page = element.jsonObject
                val title = page.getValue("title").jsonPrimitive.content
                require(title.startsWith("File:") && title.length <= 240 && title.none { it.isISOControl() })
                val cleanTitle = title.removePrefix("File:").replace('_', ' ')
                require(publicNamesInAnswer(cleanTitle) == listOf(name))
                require(Regex("(?<![\\p{L}\\p{M}-])" + Regex.escape(name) + "(?![\\p{L}\\p{M}-])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(title.replace('_', ' ')))
                val image = page.getValue("imageinfo").jsonArray.first().jsonObject
                require(image.getValue("mime").jsonPrimitive.content in setOf("image/jpeg", "image/png"))
                val meta = image.getValue("extmetadata").jsonObject
                fun field(key: String) = meta.getValue(key).jsonObject.getValue("value").jsonPrimitive.content
                val license = field("LicenseShortName").takeIf {
                    it.matches(Regex("""CC BY(?:-SA)? [1-4]\.0|CC0 1\.0|Public domain|PDM 1\.0""", RegexOption.IGNORE_CASE))
                } ?: error("Unknown license")
                val author = Jsoup.parse(field("Artist")).text().trim()
                    .takeIf { it.isNotBlank() && it.length <= 200 && !it.equals("unknown", true) && it.none { ch -> ch.isISOControl() } && !it.contains("://") } ?: error("No author")
                val rawCredit = meta["Credit"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull
                val credit = rawCredit?.let { Jsoup.parse(it).text().trim() }?.takeIf { it.isNotBlank() && it != author }
                // Do not truncate custom required attribution to fit. If unsafe, omit this candidate.
                require(credit == null || (credit.length <= 300 && credit.none { it.isISOControl() } && !credit.contains("://")))
                val thumbnail = safePhotoUrl(image.getValue("thumburl").jsonPrimitive.content, false) ?: error("Invalid thumbnail")
                val source = safePhotoUrl(image.getValue("descriptionurl").jsonPrimitive.content, true) ?: error("Invalid source")
                val sourceTitle = source.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.removePrefix("File:")?.replace('_', ' ')
                require(sourceTitle == cleanTitle)
                val segments = thumbnail.toHttpUrlOrNull()!!.pathSegments
                val thumbnailFilename = if (segments.getOrNull(2) == "thumb") segments.getOrNull(5) else segments.lastOrNull()
                require(thumbnailFilename?.replace('_', ' ') == cleanTitle)
                PublicPhoto(thumbnail, source, author, license, credit, cleanTitle)
            }.getOrNull()
        }.distinctBy { it.source }.distinctBy { it.thumbnail }.take(6)
    }.getOrDefault(emptyList())

    internal fun exactCommonsPhoto(name: String, raw: String): PublicPhoto? = exactCommonsPhotos(name, raw).firstOrNull()

    internal data class CommonsBatch(val photos: List<PublicPhoto>, val allowSecondRequest: Boolean)
    /** API errors can arrive as HTTP 200. Never fall through to another query on throttling or parsing failure. */
    internal fun commonsBatch(name: String, raw: String): CommonsBatch = runCatching {
        val root = Json.parseToJsonElement(raw).jsonObject
        val pages = (root["query"] as? JsonObject)?.get("pages") as? JsonObject
        val validPages = pages != null && pages.values.all { it is JsonObject }
        // MediaWiki format=json returns {"batchcomplete":""} when this category/generator has no members.
        val recognizedEmpty = root["query"] == null && root["batchcomplete"] == JsonPrimitive("") &&
            root.keys.all { it == "batchcomplete" || it == "servedby" }
        if ("error" in root || (!validPages && !recognizedEmpty)) CommonsBatch(emptyList(), false)
        else CommonsBatch(exactCommonsPhotos(name, raw), true)
    }.getOrDefault(CommonsBatch(emptyList(), false))

    internal suspend fun lookupPhotos(
        name: String,
        limit: Int,
        request: suspend (String, String) -> CommonsBatch = ::requestCommonsMetadata,
    ): List<PublicPhoto> {
        val category = commonsCategoryEndpoint(name) ?: return emptyList()
        val cap = limit.coerceIn(1, 6)
        val first = request(name, category)
        if (first.photos.size >= cap || !first.allowSecondRequest) return first.photos.take(cap)
        val search = commonsEndpoint(name) ?: return first.photos.take(cap)
        return (first.photos + request(name, search).photos).distinctBy { it.source }
            .distinctBy { it.thumbnail }.take(cap)
    }

    private suspend fun requestCommonsMetadata(name: String, url: String): CommonsBatch =
        suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", USER_AGENT).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resume(CommonsBatch(emptyList(), false))
            }
            override fun onResponse(call: Call, response: Response) {
                val batch = runCatching { response.use {
                    if (!it.isSuccessful || it.body.contentLength() > 262144L || it.body.source().request(262145L))
                        CommonsBatch(emptyList(), false)
                    else commonsBatch(name, it.body.source().readUtf8())
                } }.getOrDefault(CommonsBatch(emptyList(), false))
                if (continuation.isActive) continuation.resume(batch)
            }
        })
    }

    internal data class LoadedPhoto(val photo: PublicPhoto, val bytes: ByteArray)
    internal data class Overview(val name: String, val key: String?, val photos: List<LoadedPhoto>, val checkedAtMillis: Long = 0L)
    private data class CachedOverview(val value: Overview, val cap: Int, val createdNanos: Long)
    private var cachedOverview: CachedOverview? = null
    private val overviewMutex = Mutex() // One in-flight public request; repeated clicks share bounded cache.
    private const val MAX_THUMB_BYTES = 1_048_576L
    private const val CACHE_NANOS = 600_000_000_000L
    private const val EMPTY_CACHE_NANOS = 30_000_000_000L

    /** A bounded image GET prevents Coil redirects/unbounded remote loads. Only vetted URL paths. */
    private suspend fun loadThumbnail(photo: PublicPhoto): LoadedPhoto? = suspendCancellableCoroutine { continuation ->
        val url = safePhotoUrl(photo.thumbnail, false)
        if (url == null) { continuation.resume(null); return@suspendCancellableCoroutine }
        val call = client.newCall(Request.Builder().url(url).header("Accept", "image/jpeg,image/png")
            .header("User-Agent", USER_AGENT).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resume(null) }
            override fun onResponse(call: Call, response: Response) {
                val loaded = runCatching { response.use {
                    val mime = it.body.contentType()?.let { type -> "${type.type}/${type.subtype}" }
                    if (!it.isSuccessful || mime !in setOf("image/jpeg", "image/png") ||
                        it.body.contentLength() > MAX_THUMB_BYTES || it.body.source().request(MAX_THUMB_BYTES + 1)) null
                    else {
                        val bytes = it.body.source().readByteArray()
                        if (!validImageHeader(bytes, mime)) null else LoadedPhoto(photo, bytes)
                    }
                } }.getOrNull()
                if (continuation.isActive) continuation.resume(loaded)
            }
        })
    }

    internal fun validImageHeader(bytes: ByteArray, mime: String?): Boolean {
        if (bytes.size.toLong() !in 1..MAX_THUMB_BYTES) return false
        val signature = if (mime == "image/jpeg") byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())
            else if (mime == "image/png") byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) else return false
        return bytes.size > signature.size && bytes.take(signature.size).toByteArray().contentEquals(signature)
    }

    /** Explicit selected exact public name only. One successful overview, max six 1 MiB previews,
     * in process memory for ten minutes; no private photo data or disk writes. */
    suspend fun lookupOverview(name: String, limit: Int = 6): Overview? = overviewMutex.withLock {
        val cap = limit.coerceIn(3, 6)
        if (endpoint(name) == null) return@withLock null
        val entry = cachedOverview
        val ttl = if (entry?.value?.photos?.isNotEmpty() == true) CACHE_NANOS else EMPTY_CACHE_NANOS
        if (entry != null && System.nanoTime() - entry.createdNanos in 0..ttl && entry.value.name == name && entry.cap == cap)
            return@withLock entry.value
        val key = lookup(name)
        val metadata = if (key != null) lookupPhotos(name, cap) else emptyList()
        val loaded = coroutineScope {
            metadata.chunked(3).flatMap { batch -> batch.map { item -> async { loadThumbnail(item) } }.awaitAll().filterNotNull() }
        }
        val result = Overview(name, key, loaded, System.currentTimeMillis())
        cachedOverview = CachedOverview(result, cap, System.nanoTime())
        result
    }

    /** Call only from a separate, deliberate reference action; no photo or answer prose is sent. */
    suspend fun fromAnswer(answer: String, hindi: Boolean): String? {
        val name = publicNameInAnswer(answer) ?: return null
        val key = lookup(name)
        return render(name, key, hindi, if (key != null) lookupPhotos(name, 1).firstOrNull() else null)
    }
    internal fun render(name: String, key: String?, hindi: Boolean, photo: PublicPhoto? = null): String? {
        if (endpoint(name) == null) return null
        val query = encoded("$name agricultural information")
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
            val license = licenseUrl(photo.license)?.let { "[${photo.license}]($it)" } ?: photo.license
            val credit = photo.credit?.let { " · ${markdownPlain(it)}" }.orEmpty()
            "\n\n![$name](${photo.thumbnail})\n$label · [Wikimedia Commons](${photo.source}) · ${markdownPlain(photo.author)}$credit · $license"
        } else ""
        val searchLabel = if (hindi) "Google खोज (ब्राउज़र)" else "Google Search (browser)"
        val imageLabel = if (hindi) "Google Images (ब्राउज़र)" else "Google Images (browser)"
        val browserNote = if (hindi) "ये केवल ब्राउज़र लिंक हैं; Google से परिणाम ऐप में नहीं लाए गए।" else
            "Browser links only; Google results were not retrieved in the app."
        return "\n\n**$name** — $status\n[$searchLabel](https://www.google.com/search?q=$query) · [$imageLabel](https://www.google.com/search?q=$query&tbm=isch)\n$browserNote$preview"
    }
}
