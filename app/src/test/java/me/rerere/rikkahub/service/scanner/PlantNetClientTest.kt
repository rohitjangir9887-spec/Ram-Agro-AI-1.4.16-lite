package me.rerere.rikkahub.service.scanner
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.*
import org.junit.Test

class PlantNetClientTest {
    private val fixture="""{"results":[{"score":0.90734,"species":{"scientificNameWithoutAuthor":"Ajuga genevensis","commonNames":["Blue bugleweed"]},"images":[{"author":"Fabrice Rubio","license":"cc-by-sa","citation":"Fabrice Rubio / Pl@ntNet, cc-by-sa","url":{"m":"https://bs.plantnet.org/image/m/358920ed79f0e213ec90480b78b9e8880d8d5e21"}},{"author":"X","license":"cc-by-nc","citation":"X","url":{"m":"https://bs.plantnet.org/image/m/358920ed79f0e213ec90480b78b9e8880d8d5e21"}},{"author":"X","license":"cc-by","citation":"X","url":{"m":"https://example.invalid/image/m/358920ed79f0e213ec90480b78b9e8880d8d5e21"}}]},{"score":1.1,"species":{"scientificNameWithoutAuthor":"Invalid name"}}],"remainingIdentificationRequests":498}"""
    private val mockJpeg=byteArrayOf(0xff.toByte(),0xd8.toByte(),1,2,0xff.toByte(),0xd9.toByte())
    @Test fun parserUsesActualScoresAndLicensedReferenceOnly() {
        val result=PlantNetParser.parse(fixture)
        assertEquals(PlantNetStatus.Match,result.status); assertEquals(498,result.remaining)
        val candidate=result.candidates.single(); assertEquals("Ajuga genevensis",candidate.scientificName); assertEquals(.90734,candidate.score,.000001)
        assertEquals("Blue bugleweed",candidate.commonNames.single()); assertEquals("cc-by-sa",candidate.references.single().license)
        assertEquals(PlantNetStatus.NoMatch,PlantNetParser.parse("""{"results":[]}""").status)
        assertEquals(PlantNetStatus.Unavailable,PlantNetParser.parse("not-json").status)
        assertEquals(PlantNetStatus.Unavailable,PlantNetParser.parse("[".repeat(70)+"]".repeat(70)).status)
    }
    @Test fun onePostAndQuotaPreserveLocalState() = runBlocking {
        MockWebServer().use { server ->
            server.start(); server.enqueue(MockResponse().setResponseCode(200).setBody(fixture))
            val result=PlantNetClient.identifyAt(server.url("/v2/identify/all"),"mock-key-123",mockJpeg)
            assertEquals(PlantNetStatus.Match,result.status)
            val request=server.takeRequest(); assertEquals("POST",request.method)
            val url=requireNotNull(request.requestUrl); assertEquals("mock-key-123",url.queryParameter("api-key")); assertEquals("false",url.queryParameter("no-reject")); assertEquals("true",url.queryParameter("include-related-images")); assertNull(url.queryParameter("lat")); assertNull(url.queryParameter("lon"))
            val body=request.body.readUtf8(); assertTrue(body.contains("filename=\"plant.jpg\"")); assertTrue(body.contains("name=\"images\"")); assertFalse(body.contains("imageUrl"))
            server.enqueue(MockResponse().setResponseCode(429)); assertEquals(PlantNetStatus.QuotaExceeded,PlantNetClient.identifyAt(server.url("/v2/identify/all"),"mock-key-123",mockJpeg).status)
            assertEquals(2,server.requestCount)
            server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After","0")); assertEquals(PlantNetStatus.Unavailable,PlantNetClient.identifyAt(server.url("/v2/identify/all"),"mock-key-123",mockJpeg).status)
            assertEquals(3,server.requestCount)
        }
    }
    @Test fun absentKeyOrInvalidPhotoNoNetwork()=runBlocking {
        MockWebServer().use { server ->
            server.start()
            assertEquals(PlantNetStatus.MissingKey,PlantNetClient.identifyAt(server.url("/"),"",mockJpeg).status)
            assertEquals(PlantNetStatus.InvalidPhoto,PlantNetClient.identifyAt(server.url("/"),"mock-key-123",byteArrayOf(1,2)).status)
            assertEquals(0,server.requestCount)
        }
    }

    @Test fun eachReferenceKeepsItsSpeciesAndAmbiguousPhotosAreOmitted() {
        val base = PlantNetParser.parse(fixture).candidates.single()
        val common = base.references.single()
        val a = base.copy(references = listOf(common, common.copy(url = "a")))
        val b = base.copy(scientificName = "Aloe vera", references = listOf(common, common.copy(url = "b")))
        val result = PlantNetResult(PlantNetStatus.Match, listOf(a, b))
        assertEquals(listOf(a.scientificName, b.scientificName), result.namedPhotos(6).map { it.species })
        assertEquals(listOf("a", "b"), result.namedPhotos(6).map { it.photo.url })
        assertEquals(1, result.namedPhotos(1).size)
        assertTrue(result.copy(status = PlantNetStatus.Unavailable).namedPhotos(6).isEmpty())
    }
}
