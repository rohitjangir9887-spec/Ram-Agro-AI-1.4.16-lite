package com.ramagro.ai

import com.ramagro.ai.data.model.WeatherData
import com.ramagro.ai.data.model.WeatherLoadStatus
import com.ramagro.ai.data.model.WeatherWarning

/** Local refresh-derived advice, never scheduled or an official government warning. */
internal object FarmWeatherNoticePolicy {
    fun eligibleWarnings(data: WeatherData, enabled: Boolean, nowMs: Long): List<WeatherWarning> =
        if (!enabled || data.status != WeatherLoadStatus.READY || !data.live || data.isStale ||
            data.cacheExpiresAtMillis <= nowMs) emptyList()
        else data.warnings.filter { it.severity == "high" && it.id.isNotBlank() }.distinctBy { it.id }
}

internal enum class FarmAlertDelivery { PermissionDenied, AppDisabled, ChannelDisabled, Ready, Unavailable }
internal fun classifyFarmAlertDelivery(permission: Boolean, appEnabled: Boolean, channelEnabled: Boolean?): FarmAlertDelivery = when {
    !permission -> FarmAlertDelivery.PermissionDenied
    !appEnabled -> FarmAlertDelivery.AppDisabled
    channelEnabled == false -> FarmAlertDelivery.ChannelDisabled
    else -> FarmAlertDelivery.Ready
}
