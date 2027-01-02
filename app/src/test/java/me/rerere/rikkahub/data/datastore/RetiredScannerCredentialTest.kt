package me.rerere.rikkahub.data.datastore

import org.junit.Assert.*
import org.junit.Test

class RetiredScannerCredentialTest {
    private val retired = "plantnet_api_key_v1"
    private val nvidia = "nvidia_test_slot"

    @Test fun oldCredentialIsNeverReadExportedOrRestoredAndOnlyItsExactSlotIsPurged() {
        val backend = TestSecretBackend()
        backend.commit(mapOf(retired to "obsolete-test-value", nvidia to "keep-test-value"))
        val store = testSecureStore(backend)
        assertNull(store.getSecret(retired))
        assertFalse(store.hasSecret(retired))
        assertNull(store.getSecretForExport(retired))
        assertFalse(retired in store.getAllKeys())
        assertEquals("keep-test-value", store.getSecret(nvidia))
        store.purgeRetiredScannerCredential()
        assertNull(backend.get(retired))
        assertEquals("keep-test-value", backend.get(nvidia))
        store.importSecret(retired, "restored-test-value")
        store.putSecret(retired, "another-test-value")
        assertNull(backend.get(retired))
        assertEquals(setOf(nvidia), backend.keys())
    }

    @Test fun purgeFailureDoesNotExposeLegacyKeyOrDeleteOtherCredentials() {
        val backend = TestSecretBackend()
        backend.commit(mapOf(retired to "obsolete-test-value", nvidia to "keep-test-value"))
        val store = testSecureStore(backend)
        backend.failNextCommit = true
        assertThrows(SecureStorageException::class.java) { store.purgeRetiredScannerCredential() }
        assertNull(store.getSecret(retired))
        assertFalse(retired in store.getAllKeys())
        assertEquals("keep-test-value", backend.get(nvidia))
        store.purgeRetiredScannerCredential()
        assertNull(backend.get(retired))
    }
}
