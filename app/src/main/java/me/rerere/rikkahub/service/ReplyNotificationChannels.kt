package me.rerere.rikkahub.service

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Read actual notification controls; never overrides user-set importance or permission. */
internal fun replyChannelAllowed(context: Context, channel: String): Boolean = runCatching {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val channelEnabled = manager.getNotificationChannel(channel)?.importance?.let {
        it != NotificationManager.IMPORTANCE_NONE
    } ?: false
    replyNotificationAllowed(Build.VERSION.SDK_INT, runtimeGranted,
        NotificationManagerCompat.from(context).areNotificationsEnabled(), channelEnabled)
}.getOrDefault(false)
