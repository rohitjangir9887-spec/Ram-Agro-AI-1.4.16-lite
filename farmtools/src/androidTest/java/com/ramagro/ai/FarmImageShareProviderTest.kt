package com.ramagro.ai

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FarmImageShareProviderTest {
    @Test fun shareProviderGrantsOnlyItsDedicatedCachePath() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val authority = "${context.packageName}.farmimageshare"
        val provider = checkNotNull(context.packageManager.resolveContentProvider(authority, 0))
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)
        val folder = File(context.cacheDir, "farm-image-share").apply { mkdirs() }
        val shared = File.createTempFile("review-", ".jpg", folder)
        val privateFile = File.createTempFile("unshared-", ".jpg", context.cacheDir)
        val privateStorage = File.createTempFile("unshared-", ".jpg", context.filesDir)
        try {
            shared.writeBytes(byteArrayOf(1, 2, 3))
            val uri = FileProvider.getUriForFile(context, authority, shared)
            assertEquals("content", uri.scheme)
            assertEquals(authority, uri.authority)
            assertArrayEquals(byteArrayOf(1, 2, 3), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            for (file in listOf(privateFile, privateStorage)) {
                assertTrue(runCatching { FileProvider.getUriForFile(context, authority, file) }.isFailure)
            }
        } finally {
            shared.delete()
            privateFile.delete()
            privateStorage.delete()
        }
    }
}
