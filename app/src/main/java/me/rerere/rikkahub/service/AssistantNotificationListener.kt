package me.rerere.rikkahub.service

import android.service.notification.NotificationListenerService

/**
 * Compatibility service for devices where the optional access choice was already shown.
 * Ram Agro AI only reads its own active notifications via NotificationManager.
 * Never inspect, cache or forward notifications from other apps.
 */
class AssistantNotificationListener : NotificationListenerService()
