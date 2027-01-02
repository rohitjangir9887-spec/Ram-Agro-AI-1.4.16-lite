package me.rerere.rikkahub.data.ai

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class FarmPublicReferenceTest {
    @Test fun onlyExactStaticPublicBinomialAndNoPrivateTextLeavesDevice() {
        assertEquals("Agave americana", FarmPublicReference.publicNameInAnswer("Possible Agave americana; private GPS 27.1234"))
        assertNull(FarmPublicReference.publicNameInAnswer("I see Agave americana or Aloe vera"))
        assertNull(FarmPublicReference.publicNameInAnswer("GPS private-word"))
        assertNull(FarmPublicReference.endpoint("Agave americana private GPS"))
        val url = checkNotNull(FarmPublicReference.endpoint("Agave americana"))
        assertEquals("https://api.gbif.org/v2/species/match?scientificName=Agave+americana&kingdom=Plantae", url)
        val rendered = checkNotNull(FarmPublicReference.render("Agave americana", null, false))
        assertTrue(rendered.contains("could not be verified")); assertTrue(rendered.contains("google.com/search"))
        assertFalse(rendered.contains("private"))
    }
    @Test fun commonsRequestsAreBoundedPublicMetadataAndGoogleLinksDiscloseBrowserOnly() {
        val endpoint = checkNotNull(FarmPublicReference.commonsEndpoint("Agave americana"))
        assertTrue(endpoint.contains("gsrlimit=18"))
        assertTrue(endpoint.contains("iiextmetadatafilter=LicenseShortName%7CArtist%7CCredit"))
        assertNull(FarmPublicReference.commonsEndpoint("private user data"))
        val en = checkNotNull(FarmPublicReference.render("Agave americana", null, false))
        val hi = checkNotNull(FarmPublicReference.render("Agave americana", null, true))
        assertTrue(en.contains("Google Images (browser)"))
        assertTrue(en.contains("Google results were not retrieved"))
        assertTrue(hi.contains("Google Images (ब्राउज़र)"))
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/", FarmPublicReference.licenseUrl("CC BY-SA 4.0"))
        assertNull(FarmPublicReference.licenseUrl("CC BY 4.0](evil)"))
    }

    @Test fun liveTaxonomyResponseMustBeExactPlantMatchAndDoesNotClaimPhotoIdentity() {
        val sample = """{"usage":{"key":"2767031","canonicalName":"Agave americana"},"classification":[{"rank":"KINGDOM","name":"Plantae"}],"diagnostics":{"matchType":"EXACT"}}"""
        assertEquals("2767031", FarmPublicReference.exactTaxonKey("Agave americana", sample))
        assertNull(FarmPublicReference.exactTaxonKey("Agave americana", sample.replace("EXACT", "FUZZY")))
        assertNull(FarmPublicReference.exactTaxonKey("Agave americana", sample.replace("Plantae", "Animalia")))
        val text = checkNotNull(FarmPublicReference.render("Agave americana", "2767031", false))
        assertTrue(text.contains("https://www.gbif.org/species/2767031"))
        assertTrue(text.contains("does not confirm"))
    }

    @Test fun publicPestAndPathogenQueriesRequireExactKingdomAndNoPrivateText() {
        assertEquals("Spodoptera frugiperda", FarmPublicReference.publicNameInAnswer("Possible Spodoptera frugiperda"))
        assertNull(FarmPublicReference.publicNameInAnswer("Spodoptera frugiperda or Triticum aestivum"))
        assertNull(FarmPublicReference.publicNameInAnswer("xSpodoptera frugiperda"))
        assertNull(FarmPublicReference.publicNameInAnswer("कSpodoptera frugiperda"))
        assertTrue(checkNotNull(FarmPublicReference.endpoint("Spodoptera frugiperda")).endsWith("kingdom=Animalia"))
        assertTrue(checkNotNull(FarmPublicReference.endpoint("Alternaria solani")).endsWith("kingdom=Fungi"))
        assertNull(FarmPublicReference.endpoint("Spodoptera frugiperda private photo"))
        val sample = """{"usage":{"key":"42","canonicalName":"Spodoptera frugiperda"},"classification":[{"rank":"KINGDOM","name":"Animalia"}],"diagnostics":{"matchType":"EXACT"}}"""
        assertEquals("42", FarmPublicReference.exactTaxonKey("Spodoptera frugiperda", sample))
        assertNull(FarmPublicReference.exactTaxonKey("Spodoptera frugiperda", sample.replace("Animalia", "Plantae")))
        assertNull(FarmPublicReference.exactTaxonKey("Private name", sample))
    }

    @Test fun publicPhotoRequiresExactNameOfficialUrlsLicenseAndAuthor() {
        val sample = """{"query":{"pages":{"1":{"title":"File:Agave americana flower.jpg","imageinfo":[{"mime":"image/jpeg","thumburl":"https://upload.wikimedia.org/wikipedia/commons/thumb/a/a1/Agave_americana_flower.jpg/640px-Agave_americana_flower.jpg?utm_source=test","descriptionurl":"https://commons.wikimedia.org/wiki/File:Agave_americana_flower.jpg","extmetadata":{"LicenseShortName":{"value":"CC BY-SA 4.0"},"Artist":{"value":"<a>Example Author</a>"}}}]}}}}"""
        val photo = checkNotNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample))
        assertEquals("Example Author", photo.author)
        assertFalse(photo.thumbnail.contains("utm_source"))
        assertNull(FarmPublicReference.exactCommonsPhoto("Aloe vera", sample))
        assertNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample.replace("upload.wikimedia.org", "example.com")))
        assertNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample.replace("CC BY-SA 4.0", "unknown")))
        assertNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample.replace("<a>Example Author</a>", "")))
        assertFalse(checkNotNull(FarmPublicReference.render("Agave americana", null, false, photo)).contains("![" ))
        val rendered = checkNotNull(FarmPublicReference.render("Agave americana", "123", false, photo))
        assertTrue(rendered.contains("![Agave americana]("))
        assertTrue(rendered.contains("[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)"))
    }

    @Test fun multiplePhotosRequireSameTaxonMatchingFileSourceDistinctPathsAndLicenses() {
        fun page(title: String, license: String = "CC BY 4.0", author: String = "Public Author", host: String = "upload.wikimedia.org", sourceFile: String = title): String {
            val encoded = title.replace(' ', '_')
            return """{"title":"File:$title","imageinfo":[{"mime":"image/jpeg","thumburl":"https://$host/wikipedia/commons/thumb/a/aa/$encoded/640px-$encoded","descriptionurl":"https://commons.wikimedia.org/wiki/File:${sourceFile.replace(' ', '_')}","extmetadata":{"LicenseShortName":{"value":"$license"},"Artist":{"value":"$author"}}}]}"""
        }
        val pages = listOf(page("Cynodon dactylon 1.jpg"), page("Cynodon dactylon 2.jpg"), page("Cynodon dactylon 3.jpg"),
            page("Cynodon dactylon 1.jpg"), page("Aloe vera.jpg"), page("Cynodon dactylon and Aloe vera.jpg"),
            page("Cynodon dactylon 4.jpg", "Unknown"), page("Cynodon dactylon 5.jpg", host = "bad.example"),
            page("Cynodon dactylon 6.jpg", sourceFile = "Other file.jpg"),
            page("Cynodon dactylon 7.jpg"), page("Cynodon dactylon 8.jpg"), page("Cynodon dactylon 9.jpg"), page("Cynodon dactylon 10.jpg"))
        val raw = """{"query":{"pages":{${pages.mapIndexed { i, p -> "\"$i\":$p" }.joinToString(",")}}}}"""
        val valid = FarmPublicReference.exactCommonsPhotos("Cynodon dactylon", raw)
        assertEquals(6, valid.size)
        assertEquals(6, valid.map { it.source }.distinct().size)
        assertEquals(setOf("Cynodon dactylon 1.jpg", "Cynodon dactylon 2.jpg", "Cynodon dactylon 3.jpg",
            "Cynodon dactylon 7.jpg", "Cynodon dactylon 8.jpg", "Cynodon dactylon 9.jpg"), valid.map { it.title }.toSet())
        assertNull(FarmPublicReference.endpoint("Grass"))
        assertNull(FarmPublicReference.endpoint("Plant"))
        assertEquals(emptyList<FarmPublicReference.PublicPhoto>(), FarmPublicReference.exactCommonsPhotos("Grass", raw))
        assertTrue(FarmPublicReference.supportedNames().contains("Cynodon dactylon"))
    }

    @Test fun onlyBoundedExpectedImageHeadersPass() {
        assertTrue(FarmPublicReference.validImageHeader(byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte(),1), "image/jpeg"))
        assertFalse(FarmPublicReference.validImageHeader(byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte(),1), "text/html"))
        assertFalse(FarmPublicReference.validImageHeader(ByteArray(1_048_577), "image/png"))
        assertFalse(FarmPublicReference.validImageHeader(byteArrayOf(1,2,3), "image/png"))
    }
    @Test fun categoryEndpointIsAnExactAllowlistedPublicNameAndBounded() {
        val category = checkNotNull(FarmPublicReference.commonsCategoryEndpoint("Triticum aestivum"))
        assertTrue(category.contains("gcmtitle=Category%3ATriticum+aestivum"))
        assertTrue(category.contains("gcmnamespace=6"))
        assertTrue(category.contains("gcmtype=file"))
        assertTrue(category.contains("gcmlimit=18"))
        assertTrue(category.contains("maxlag=5"))
        assertNull(FarmPublicReference.commonsCategoryEndpoint("Triticum aestivum private GPS"))
        val busy = FarmPublicReference.commonsBatch("Triticum aestivum", """{"error":{"code":"maxlag"}}""")
        assertFalse(busy.allowSecondRequest)
        assertTrue(busy.photos.isEmpty())
        assertFalse(FarmPublicReference.commonsBatch("Triticum aestivum", "malformed").allowSecondRequest)
        listOf(
            """{"foo":"bar"}""",
            """{"query":{"pages":[]}}""",
            """{"query":{"pages":{"1":"bad"}}}""",
            """{"batchcomplete":"","query":{"pages":null}}""",
            """{"batchcomplete":"","foo":"bar"}""",
            """{"error":{"code":"ratelimited"},"query":{"pages":{}}}""",
        ).forEach { malformed ->
            assertFalse(FarmPublicReference.commonsBatch("Triticum aestivum", malformed).allowSecondRequest)
        }
        assertTrue(FarmPublicReference.commonsBatch("Triticum aestivum", """{"query":{"pages":{}}}""").allowSecondRequest)
        assertTrue(FarmPublicReference.commonsBatch("Triticum aestivum", """{"batchcomplete":""}""").allowSecondRequest)
        assertTrue(FarmPublicReference.commonsBatch("Triticum aestivum", """{"batchcomplete":"","servedby":"mw"}""").allowSecondRequest)
    }

    @Test fun categoryFirstSearchFallbackDeduplicatesAndNeverRetriesRateLimit() = runBlocking {
        val name = "Triticum aestivum"
        val one = FarmPublicReference.PublicPhoto("https://upload.wikimedia.org/one", "https://commons.wikimedia.org/wiki/File:one", "A", "CC BY 4.0")
        val two = FarmPublicReference.PublicPhoto("https://upload.wikimedia.org/two", "https://commons.wikimedia.org/wiki/File:two", "B", "CC BY 4.0")
        val calls = mutableListOf<String>()
        val photos = FarmPublicReference.lookupPhotos(name, 3) { n, url ->
            assertEquals(name, n)
            calls += url
            if (url.contains("categorymembers")) FarmPublicReference.CommonsBatch(listOf(one), true)
            else FarmPublicReference.CommonsBatch(listOf(one, two), true)
        }
        assertEquals(listOf(one, two), photos)
        assertEquals(2, calls.size)
        assertTrue(calls.first().contains("categorymembers"))
        assertTrue(calls.last().contains("generator=search"))
        calls.clear()
        val noRetry = FarmPublicReference.lookupPhotos(name, 3) { _, url ->
            calls += url
            FarmPublicReference.CommonsBatch(emptyList(), false)
        }
        assertTrue(noRetry.isEmpty())
        assertEquals(1, calls.size)
        calls.clear()
        assertEquals(listOf(one), FarmPublicReference.lookupPhotos(name, 1) { _, url ->
            calls += url
            FarmPublicReference.CommonsBatch(listOf(one), true)
        })
        assertEquals(1, calls.size)
        calls.clear()
        assertTrue(FarmPublicReference.lookupPhotos("private location", 3) { _, url ->
            calls += url
            error("Private query reached a public endpoint")
        }.isEmpty())
        assertTrue(calls.isEmpty())
    }

}
