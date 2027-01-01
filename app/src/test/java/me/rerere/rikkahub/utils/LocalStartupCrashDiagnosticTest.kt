package me.rerere.rikkahub.utils

import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test

class LocalStartupCrashDiagnosticTest {
    @Test fun formatterOmitsMessagesFilesAndUntrustedNames() {
        val c = IllegalArgumentException("NVIDIA_SECRET_123 private photo path")
        c.stackTrace = arrayOf(StackTraceElement("com.ramagro.ai.Farm", "load", "/private/location.jpg", 41))
        val error = IllegalStateException("Gps: 27.1,75.2", c)
        error.stackTrace = arrayOf(StackTraceElement("bad class=PRIVATE", "apply", "hidden.kt", 7))
        val text = LocalCrashDiagnostics.formatFailure(error, "1.4.16-lite", "56", 36, "arm64-v8a",
            LocalCrashDiagnostics.Stage.ONLINE_MAP, 1234L, 234L, 16384L)
        assertTrue(text.contains("Last stage: ONLINE_MAP"))
        assertTrue(text.contains("ABI: arm64-v8a"))
        assertTrue(text.contains("Memory page bytes: 16384"))
        assertTrue(text.contains("Exception: java.lang.IllegalStateException"))
        assertTrue(text.contains("com.ramagro.ai.Farm.load:41"))
        assertFalse(text.contains("NVIDIA_SECRET_123"))
        assertFalse(text.contains("Gps:"))
        assertFalse(text.contains("/private"))
        assertFalse(text.contains("hidden.kt"))
        assertFalse(text.contains("bad class=PRIVATE"))
        assertTrue(text.length <= 8192)
    }
    @Test fun formatterBoundsStackAndAbi() {
        val error = RuntimeException("never include me")
        error.stackTrace = Array(1000) { StackTraceElement("a.b.C$it", "render", "private", it) }
        val text = LocalCrashDiagnostics.formatFailure(error, "1.4.16-lite", "56", 35, "x86_64 secret",
            LocalCrashDiagnostics.Stage.BATTERY, 456L, 345L)
        assertTrue(text.contains("ABI: unknown"))
        assertTrue(text.contains("a.b.C23.render:23"))
        assertFalse(text.contains("a.b.C24.render:24"))
        assertFalse(text.contains("private"))
        assertFalse(text.contains("secret"))
    }
    @Test fun recorderFailureStillDelegatesOriginalUncaughtException() {
        val original = IllegalStateException("example")
        var delegated: Throwable? = null
        val handler = LocalCrashDiagnostics.RecordingHandler(
            Thread.UncaughtExceptionHandler { _, error -> delegated = error }, AtomicBoolean(),
            { throw AssertionError("disk unavailable") }, { fail("unexpected fallback") })
        handler.uncaughtException(Thread.currentThread(), original)
        assertSame(original, delegated)
    }
    @Test fun nestedProviderHandlersOnlyRecordOnceAndNeverMaskFailure() {
        var writes = 0
        var delegates = 0
        val entered = AtomicBoolean(false)
        val previous = LocalCrashDiagnostics.RecordingHandler(Thread.UncaughtExceptionHandler { _, _ -> delegates++ }, entered,
            { writes++ }, { fail("unexpected fallback") })
        val wrapper = LocalCrashDiagnostics.RecordingHandler(previous, entered, { writes++ }, { fail("unexpected fallback") })
        wrapper.uncaughtException(Thread.currentThread(), RuntimeException())
        assertEquals(1, writes)
        assertEquals(1, delegates)
    }
}
