package me.rerere.rikkahub.service.scanner

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

internal enum class PlantNetStatus { Match, NoMatch, InvalidKey, QuotaExceeded, Unavailable, InvalidPhoto, MissingKey }
internal data class PlantNetReference(val url:String,val author:String,val license:String,val citation:String)
internal data class PlantNetCandidate(val scientificName:String,val commonNames:List<String>,val score:Double,val references:List<PlantNetReference>)
internal data class PlantNetResult(val status:PlantNetStatus,val candidates:List<PlantNetCandidate> = emptyList(),val remaining:Int? = null)
internal object PlantNetParser {
    private fun JsonObject.string(name:String) = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun text(value:String?, limit:Int) = value?.trim()?.takeIf { it.isNotEmpty() && it.length <= limit && it.none { c -> c.isISOControl() || c == '<' || c == '>' } }
    private val namePattern = Regex("[\\p{L}×][\\p{L}\\p{M}. ×'’()-]{1,149}")
    private val licensePattern = Regex("cc-by(?:-sa)?(?:-2\\.0|-2\\.5|-3\\.0|-4\\.0)?|cc0(?:-1\\.0)?|public-domain", RegexOption.IGNORE_CASE)
    private fun reference(node:JsonElement):PlantNetReference? {
        val item=node as? JsonObject ?: return null
        val author=text(item.string("author"),160) ?: return null
        val license=text(item.string("license"),50)?.lowercase(Locale.ROOT)?.takeIf { licensePattern.matches(it) } ?: return null
        val citation=text(item.string("citation"),300) ?: return null
        val urlObj=item["url"] as? JsonObject ?: return null
        val url=(urlObj.string("m") ?: urlObj.string("s"))?.toHttpUrlOrNull() ?: return null
        if (!allowedReferenceUrl(url.toString())) return null
        return PlantNetReference(url.toString(),author,license,citation)
    }
    fun allowedReferenceUrl(raw: String): Boolean {
        val url=raw.toHttpUrlOrNull() ?: return false
        return url.scheme=="https" && url.host=="bs.plantnet.org" && url.port==443 && url.username.isEmpty() && url.password.isEmpty() && url.query==null && url.fragment==null && Regex("/image/[ms]/[0-9a-f]{40}").matches(url.encodedPath)
    }
    // Bound nesting before handing untrusted external JSON to its parser.
    private fun depthOkay(raw: String): Boolean {
        var depth=0; var quoted=false; var escaped=false
        for (c in raw) {
            if(quoted) { if(escaped) escaped=false else if(c=='\\') escaped=true else if(c=='"') quoted=false }
            else when(c) { '"' -> quoted=true; '{','[' -> {depth++; if(depth>64) return false}; '}',']' -> {depth--; if(depth<0) return false} }
        }
        return depth==0 && !quoted
    }
    fun parse(raw:String):PlantNetResult = try {
        require(raw.length <= 256*1024 && depthOkay(raw))
        val root=Json.parseToJsonElement(raw) as? JsonObject ?: error("Invalid response")
        val rows=root["results"] as? JsonArray ?: error("Invalid results")
        val quota=(root["remainingIdentificationRequests"] as? JsonPrimitive)?.intOrNull?.takeIf { it>=0 }
        val candidates=rows.asSequence().mapNotNull { element ->
            val row=element as? JsonObject ?: return@mapNotNull null
            val score=(row["score"] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() && it in 0.0..1.0 } ?: return@mapNotNull null
            val species=row["species"] as? JsonObject ?: return@mapNotNull null
            val scientific=text(species.string("scientificNameWithoutAuthor"),150)?.takeIf { namePattern.matches(it) && it.contains(' ') } ?: return@mapNotNull null
            val names=(species["commonNames"] as? JsonArray).orEmpty().asSequence().mapNotNull { text((it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull,100) }.distinct().take(3).toList()
            val refs=(row["images"] as? JsonArray).orEmpty().asSequence().mapNotNull(::reference).distinctBy { it.url }.take(3).toList()
            PlantNetCandidate(scientific,names,score,refs)
        }.sortedByDescending { it.score }.distinctBy { it.scientificName }.take(3).toList()
        if (rows.isNotEmpty() && candidates.isEmpty()) PlantNetResult(PlantNetStatus.Unavailable,remaining=quota)
        else PlantNetResult(if (candidates.isEmpty()) PlantNetStatus.NoMatch else PlantNetStatus.Match,candidates,quota)
    } catch (_: Exception) { PlantNetResult(PlantNetStatus.Unavailable) }
}

/** Keep each example attached to its species, including when several alternatives exist. */
internal data class NamedReference(val species: String, val photo: PlantNetReference)

internal fun PlantNetResult.namedPhotos(limit: Int): List<NamedReference> {
    if (status != PlantNetStatus.Match) return emptyList()
    val all = candidates.flatMap { candidate ->
        candidate.references.map { NamedReference(candidate.scientificName, it) }
    }
    // A shared URL attributed to different species is ambiguous. Do not display it.
    return all.groupBy { it.photo.url }.values.mapNotNull { group ->
        group.first().takeIf { first -> group.all { it.species == first.species } }
    }.take(limit.coerceIn(0, 6))
}
