package me.rerere.rikkahub

import android.app.Instrumentation
import android.content.ClipData
import android.content.ComponentName
import android.net.Uri
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ExternalLauncherSecurityTest {
    @Test fun onlySanitizedLauncherIsExportedAndTrustedRouteIsPrivate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        assertTrue(pm.getActivityInfo(ComponentName(context, LauncherActivity::class.java), 0).exported)
        assertFalse(pm.getActivityInfo(ComponentName(context, RouteActivity::class.java), 0).exported)
        val launch = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0)
        assertEquals(LauncherActivity::class.java.name, launch?.activityInfo?.name)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Observe the actual received Activity in the instrumented main process.
        // The lightweight launcher runs in :recovery, so intercepting its startActivity
        // call with a main-process Instrumentation monitor would miss the boundary.
        assertEquals("${context.packageName}:recovery",
            pm.getActivityInfo(ComponentName(context, LauncherActivity::class.java), 0).processName)
        assertEquals(context.packageName,
            pm.getActivityInfo(ComponentName(context, RouteActivity::class.java), 0).processName)
        val monitor = instrumentation.addMonitor(RouteActivity::class.java.name, null, false)
        var delivered: android.app.Activity? = null
        val grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        val clean = try {
            context.startActivity(Intent(context, LauncherActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or grantFlags)
                putExtra("conversationId", "untrusted-fixture")
                data = Uri.parse("https://example.invalid/launcher-fixture")
                clipData = ClipData.newPlainText("untrusted", "fixture")
            })
            val route = requireNotNull(monitor.waitForActivityWithTimeout(20_000)) {
                "Launcher did not deliver its private route to the main process"
            }
            delivered = route
            var received: Intent? = null
            instrumentation.runOnMainSync { received = Intent(route.intent) }
            requireNotNull(received)
        } finally {
            instrumentation.removeMonitor(monitor)
            delivered?.let { route -> instrumentation.runOnMainSync { route.finish() } }
        }
        assertEquals(context.packageName, clean.component?.packageName)
        assertEquals(RouteActivity::class.java.name, clean.component?.className)
        assertNull(clean.extras); assertNull(clean.data); assertNull(clean.clipData)
        assertEquals(0, clean.flags and grantFlags)
    }

    @Test fun recoveryLauncherShowsSafeLocalReportBeforeMainStartup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val marker = java.io.File(context.noBackupFilesDir, "local-startup-crash-v1.txt")
        val ack = java.io.File(context.noBackupFilesDir, "local-startup-crash-ack-v1.txt")
        // Synthetic, disposable-release test only. Never replace an existing report.
        assertFalse("Unexpected existing crash report", marker.exists())
        assertFalse("Unexpected existing report acknowledgment", ack.exists())
        val stamp = System.currentTimeMillis()
        // The test APK runs against R8-minified code. Use platform APIs, not
        // synthetic Kotlin stdlib bridges that the app itself may not reference.
        val fixture = "Ram Agro AI local Java crash diagnostic\nRecorded epoch ms: $stamp\n" +
            "Version: 1.4.16-lite build 57\nLast stage: ONLINE_MAP\nException: FixtureOnly\n"
        java.nio.file.Files.write(marker.toPath(), fixture.toByteArray(java.nio.charset.StandardCharsets.UTF_8),
            java.nio.file.StandardOpenOption.CREATE_NEW)
        try {
            context.startActivity(Intent(context, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val automation = instrumentation.uiAutomation
            val deadline = android.os.SystemClock.uptimeMillis() + 20_000
            var seen = false
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                val root = automation.rootInActiveWindow
                if (root != null && root.packageName?.toString() == context.packageName) {
                    val report = root.findAccessibilityNodeInfosByText("FixtureOnly")
                    val copy = arrayOf("Copy report", "रिपोर्ट कॉपी करें").any { label ->
                        root.findAccessibilityNodeInfosByText(label).any { it.isVisibleToUser && it.isEnabled }
                    }
                    if (report.any { it.isVisibleToUser } && copy) {
                        val cancel = arrayOf(context.getString(android.R.string.cancel), "Cancel", "रद्द करें")
                            .firstNotNullOfOrNull { label ->
                                root.findAccessibilityNodeInfosByText(label)
                                    .firstOrNull { it.isVisibleToUser && it.isEnabled && it.isClickable }
                            }
                        if (cancel != null) {
                            assertTrue(cancel.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                            seen = true
                            break
                        }
                    }
                }
                android.os.SystemClock.sleep(200)
            }
            assertTrue("Actual separate recovery dialog was not visible/cancellable", seen)
            assertTrue(marker.exists())
            assertFalse("Cancel must not acknowledge the report", ack.exists())
        } finally {
            marker.delete()
        }
    }
}
