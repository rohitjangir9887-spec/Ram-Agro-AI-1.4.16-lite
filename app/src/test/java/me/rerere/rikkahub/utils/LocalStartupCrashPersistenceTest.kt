package me.rerere.rikkahub.utils

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = Application::class)
class LocalStartupCrashPersistenceTest {
    @Test fun acknowledgeOnlyThisIncidentAndNewCrashRemainsPending() {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.noBackupFilesDir, "local-startup-crash-v1.txt")
        val ack = File(context.noBackupFilesDir, "local-startup-crash-ack-v1.txt")
        file.delete(); ack.delete()
        val now = System.currentTimeMillis()
        fun fixture(epoch: Long) = LocalCrashDiagnostics.formatFailure(IllegalStateException("private error message"),
            "1.4.16-lite", "56", 35, "arm64-v8a", LocalCrashDiagnostics.Stage.ONLINE_MAP, epoch, 850L)
        try {
            file.writeText(fixture(now - 2000L))
            val first = requireNotNull(LocalCrashDiagnostics.pending(context))
            assertFalse(first.text.contains("private error message"))
            LocalCrashDiagnostics.acknowledge(context, first)
            assertNull(LocalCrashDiagnostics.pending(context))
            file.writeText(fixture(now - 1000L))
            val second = requireNotNull(LocalCrashDiagnostics.pending(context))
            assertNotEquals(first.id, second.id)
            assertEquals(now - 1000L, second.epochMs)
            file.writeText(fixture(now - 90_000_000L))
            assertNull(LocalCrashDiagnostics.pending(context))
        } finally { file.delete(); ack.delete() }
    }
}
