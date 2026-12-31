package me.rerere.rikkahub

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.ComponentName
import android.net.Uri
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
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
        val captured = AtomicReference<Intent>()
        val delivered = CountDownLatch(1)
        // Observe the real installed launcher boundary, not a method that R8 may inline.
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != RouteActivity::class.java.name ||
                    intent.component?.packageName != context.packageName) return null
                captured.set(Intent(intent))
                delivered.countDown()
                // Suppress only the onward route in this test, keeping app state unchanged.
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        val clean = try {
            context.startActivity(Intent(context, LauncherActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                putExtra("conversationId", "untrusted-fixture")
                data = Uri.parse("https://example.invalid/launcher-fixture")
                clipData = ClipData.newPlainText("untrusted", "fixture")
            })
            assertTrue("Launcher did not attempt to open its private route", delivered.await(10, TimeUnit.SECONDS))
            requireNotNull(captured.get())
        } finally {
            instrumentation.removeMonitor(monitor)
        }
        assertEquals(context.packageName, clean.component?.packageName)
        assertEquals(RouteActivity::class.java.name, clean.component?.className)
        assertNull(clean.extras); assertNull(clean.data); assertNull(clean.clipData)
        assertEquals(0, clean.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
    }
}
