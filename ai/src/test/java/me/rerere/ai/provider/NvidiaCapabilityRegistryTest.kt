package me.rerere.ai.provider

import org.junit.Assert.*
import org.junit.Test

class NvidiaCapabilityRegistryTest {
    @Test fun requestedInventoryContainsDistinctExactSelectorsAndTypedCapabilities() {
        val rows = NvidiaCapabilityRegistry.entries
        assertEquals(14, rows.size)
        assertEquals(14, rows.map { it.modelId }.toSet().size)
        assertEquals(5, rows.count { it.ordinaryChatCandidate })
        assertEquals(7, rows.count { it.freeEndpoint == NvidiaFreeEndpoint.ADVERTISED_TRIAL })
        assertEquals(5, rows.count { it.freeEndpoint == NvidiaFreeEndpoint.NOT_AVAILABLE })
        assertEquals(2, rows.count { it.freeEndpoint == NvidiaFreeEndpoint.DEPRECATED })
        assertTrue(rows.all { it.modelId.startsWith("nvidia/") && it.endpoint.startsWith("https://") })
        assertEquals(setOf(
            "nvidia/nemotron-3.5-bolt-e4b", "nvidia/nemotron-3.5-super-vl-120b-a12b",
            "nvidia/nemotron-3-ultra-550b-a55b", "nvidia/nemotron-3.5-lightning-30b-a3b",
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning",
        ), NvidiaCapabilityRegistry.automaticChatIds)
    }

    @Test fun specializedContractsNeverEnterFarmerAnswerRoutingEvenIfChatEndpointShared() {
        val byId = NvidiaCapabilityRegistry::find
        val decision = requireNotNull(byId("nvidia/nemotron-3.5-decision-8b"))
        assertEquals(NvidiaCapability.DECISION, decision.capability)
        assertTrue(decision.endpoint.endsWith("/systemone"))
        val parse = requireNotNull(byId("nvidia/nemotron-3.5-parse"))
        assertEquals(NvidiaCapability.DOCUMENT_PARSE, parse.capability)
        assertTrue(parse.endpoint.endsWith("/parse"))
        for (row in NvidiaCapabilityRegistry.entries.filterNot { it.ordinaryChatCandidate }) {
            assertTrue(NvidiaCapabilityRegistry.isSpecialist(row.modelId))
            assertTrue(NvidiaCapabilityRegistry.isSpecialist("stg/" + row.modelId.uppercase()))
            assertFalse(row.modelId in NvidiaCapabilityRegistry.automaticChatIds)
            assertFalse(row.ordinaryChatCandidate)
        }
        assertTrue(NvidiaCapabilityRegistry.isSpecialist("nvidia/nemotron-3.5-content-safety"))
        assertFalse(NvidiaCapabilityRegistry.isSpecialist("nvidia/nemotron-3.5-bolt-e4b"))
        assertNull(byId("arbitrary/nemotron-3.5-bolt-e4b"))
        assertNull(byId("stg/nvidia/nemotron-3.5-bolt-e4b"))
    }

    @Test fun mediaAndUnavailableEmbeddingContractsRemainDistinct() {
        val bolt = requireNotNull(NvidiaCapabilityRegistry.find("nvidia/nemotron-3.5-bolt-e4b"))
        val visual = requireNotNull(NvidiaCapabilityRegistry.find("nvidia/nemotron-3.5-super-vl-120b-a12b"))
        val omni = requireNotNull(NvidiaCapabilityRegistry.find("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"))
        assertEquals(setOf(NvidiaInputMedia.TEXT), bolt.inputMedia)
        assertTrue(NvidiaInputMedia.IMAGE in visual.inputMedia)
        assertTrue(NvidiaInputMedia.VIDEO in visual.inputMedia)
        assertFalse(NvidiaInputMedia.AUDIO in visual.inputMedia)
        assertTrue(NvidiaInputMedia.AUDIO in omni.inputMedia)
        for (row in NvidiaCapabilityRegistry.entries.filter { it.capability == NvidiaCapability.EMBEDDING }) {
            assertTrue(row.endpoint.endsWith("/embeddings"))
            assertFalse(row.ordinaryChatCandidate)
            assertNotEquals(NvidiaFreeEndpoint.ADVERTISED_TRIAL, row.freeEndpoint)
        }
        assertEquals(NvidiaFreeEndpoint.DEPRECATED,
            NvidiaCapabilityRegistry.find("nvidia/nemotron-3-embed-1b")?.freeEndpoint)
    }
}
