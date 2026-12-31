package com.ramagro.ai

import com.ramagro.ai.data.model.WeatherData
import com.ramagro.ai.data.model.WeatherLoadStatus
import com.ramagro.ai.data.model.WeatherWarning
import org.junit.Assert.*
import org.junit.Test

class FarmWeatherNoticePolicyTest {
    private val high = WeatherWarning("rain", "Rain", "Regional estimate", "high", source = "Open-Meteo")
    private val fresh = WeatherData(status = WeatherLoadStatus.READY, live = true, isStale = false,
        cacheExpiresAtMillis = 2000, warnings = listOf(high, high, high.copy(id = "low", severity = "low")))
    @Test fun onlyFreshEnabledHighWarningsAndNoDuplicates() {
        assertEquals(listOf(high), FarmWeatherNoticePolicy.eligibleWarnings(fresh, true, 1000))
        assertTrue(FarmWeatherNoticePolicy.eligibleWarnings(fresh, false, 1000).isEmpty())
        assertTrue(FarmWeatherNoticePolicy.eligibleWarnings(fresh.copy(live = false), true, 1000).isEmpty())
        assertTrue(FarmWeatherNoticePolicy.eligibleWarnings(fresh.copy(isStale = true), true, 1000).isEmpty())
        assertTrue(FarmWeatherNoticePolicy.eligibleWarnings(fresh, true, 2000).isEmpty())
        assertTrue(FarmWeatherNoticePolicy.eligibleWarnings(fresh.copy(status = WeatherLoadStatus.ERROR), true, 1000).isEmpty())
    }
    @Test fun permissionAppAndChannelStatesRemainDistinct() {
        assertEquals(FarmAlertDelivery.PermissionDenied, classifyFarmAlertDelivery(false, false, false))
        assertEquals(FarmAlertDelivery.AppDisabled, classifyFarmAlertDelivery(true, false, true))
        assertEquals(FarmAlertDelivery.ChannelDisabled, classifyFarmAlertDelivery(true, true, false))
        assertEquals(FarmAlertDelivery.Ready, classifyFarmAlertDelivery(true, true, true))
        assertEquals(FarmAlertDelivery.Ready, classifyFarmAlertDelivery(true, true, null))
    }
}
