package me.rerere.rikkahub.data.ai

import org.junit.Assert.*
import org.junit.Test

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
    @Test fun liveTaxonomyResponseMustBeExactPlantMatchAndDoesNotClaimPhotoIdentity() {
        val sample = """{"usage":{"key":"2767031","canonicalName":"Agave americana"},"classification":[{"rank":"KINGDOM","name":"Plantae"}],"diagnostics":{"matchType":"EXACT"}}"""
        assertEquals("2767031", FarmPublicReference.exactTaxonKey("Agave americana", sample))
        assertNull(FarmPublicReference.exactTaxonKey("Agave americana", sample.replace("EXACT", "FUZZY")))
        assertNull(FarmPublicReference.exactTaxonKey("Agave americana", sample.replace("Plantae", "Animalia")))
        val text = checkNotNull(FarmPublicReference.render("Agave americana", "2767031", false))
        assertTrue(text.contains("https://www.gbif.org/species/2767031"))
        assertTrue(text.contains("does not confirm"))
    }

    @Test fun publicPhotoRequiresExactNameOfficialUrlsLicenseAndAuthor() {
        val sample = """{"query":{"pages":{"1":{"title":"File:Agave americana flower.jpg","imageinfo":[{"mime":"image/jpeg","thumburl":"https://upload.wikimedia.org/wikipedia/commons/thumb/a/a1/Agave.jpg/640px-Agave.jpg?utm_source=test","descriptionurl":"https://commons.wikimedia.org/wiki/File:Agave.jpg","extmetadata":{"LicenseShortName":{"value":"CC BY-SA 4.0"},"Artist":{"value":"<a>Example Author</a>"}}}]}}}}"""
        val photo = checkNotNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample))
        assertEquals("Example Author", photo.author)
        assertFalse(photo.thumbnail.contains("utm_source"))
        assertNull(FarmPublicReference.exactCommonsPhoto("Aloe vera", sample))
        assertNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample.replace("upload.wikimedia.org", "example.com")))
        assertNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample.replace("CC BY-SA 4.0", "unknown")))
        assertNull(FarmPublicReference.exactCommonsPhoto("Agave americana", sample.replace("<a>Example Author</a>", "")))
        assertFalse(checkNotNull(FarmPublicReference.render("Agave americana", null, false, photo)).contains("![" ))
        assertTrue(checkNotNull(FarmPublicReference.render("Agave americana", "123", false, photo)).contains("![Agave americana]("))
    }
}
