package me.rerere.rikkahub.weather

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.ramagro.ai.FarmPublicMapConsent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FarmPublicMapConsentTest {
    @Test fun weatherConsentDoesNotEnablePublicMapButExplicitChoicePersists() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ramagro_public_map", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE).edit()
            .putString("selected", "{\"latitude\":27.65,\"longitude\":75.15}").commit()
        assertFalse(FarmPublicMapConsent.enabled(context))
        assertTrue(FarmPublicMapConsent.setEnabled(context, true))
        assertTrue(FarmPublicMapConsent.enabled(context))
        assertTrue(FarmPublicMapConsent.setEnabled(context, false))
        assertFalse(FarmPublicMapConsent.enabled(context))
    }
    @Test fun inaccessiblePreferenceStoreFailsClosedWithoutCrashing() {
        val context = RuntimeEnvironment.getApplication()
        val broken = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                throw SecurityException("unavailable")
            }
        }
        try {
            assertFalse(FarmPublicMapConsent.setEnabled(broken, true))
            assertFalse(FarmPublicMapConsent.enabled(broken))
        } finally { assertTrue(FarmPublicMapConsent.setEnabled(context, false)) }
    }
}
