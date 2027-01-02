package me.rerere.rikkahub.ui.motion

import me.rerere.rikkahub.Screen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPolicyTest {
    @Test
    fun chatAndMenuUseTopLevelFade() {
        assertTrue(
            shouldUseTopLevelFade(
                initialRoute = "$CHAT_ROUTE_BASE/{id}",
                targetRoute = MENU_ROUTE
            )
        )
    }

    @Test
    fun menuAndSettingDoNotUseTopLevelFade() {
        assertFalse(
            shouldUseTopLevelFade(
                initialRoute = MENU_ROUTE,
                targetRoute = SETTING_ROUTE
            )
        )
    }

    @Test
    fun settingDetailsStayHierarchical() {
        assertFalse(
            shouldUseTopLevelFade(
                initialRoute = SETTING_ROUTE,
                targetRoute = Screen.SettingDisplay.serializer().descriptor.serialName
            )
        )
    }

    @Test
    fun settingDisplayIsNotTopLevel() {
        assertFalse(isTopLevelRootRoute(Screen.SettingDisplay.serializer().descriptor.serialName))
    }

    @Test
    fun canonicalWeatherEntryNeverBlendsTheDepartingPageButOtherRoutesKeepMotion() {
        assertTrue(shouldEnterWeatherDirectly("$CHAT_ROUTE_BASE/{id}", WEATHER_ROUTE))
        assertTrue(shouldEnterWeatherDirectly(MENU_ROUTE, WEATHER_ROUTE))
        assertTrue(shouldEnterWeatherDirectly(SETTING_ROUTE, WEATHER_ROUTE))
        assertFalse(shouldEnterWeatherDirectly(WEATHER_ROUTE, WEATHER_ROUTE))
        assertFalse(shouldEnterWeatherDirectly(WEATHER_ROUTE, CHAT_ROUTE_BASE))
        assertFalse(shouldEnterWeatherDirectly(CHAT_ROUTE_BASE, SETTING_ROUTE))
        assertFalse(shouldEnterWeatherDirectly(CHAT_ROUTE_BASE, null))
    }

    @Test
    fun sectionExpandIsFadeOnlyWhenReduceMotion() {
        assertTrue(MotionPolicy(reduceMotion = true).sectionExpandFadesOnly())
        assertFalse(MotionPolicy(reduceMotion = false).sectionExpandFadesOnly())
    }
}
