package me.rerere.rikkahub

import android.content.ComponentName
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
        val clean = cleanMainLaunchIntent(context)
        assertEquals(RouteActivity::class.java.name, clean.component?.className)
        assertNull(clean.extras); assertNull(clean.data); assertNull(clean.clipData)
        assertEquals(0, clean.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
    }
}
