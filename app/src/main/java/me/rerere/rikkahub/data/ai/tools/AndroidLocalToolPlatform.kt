package me.rerere.rikkahub.data.ai.tools

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.ui.ImageGenerationItem
import me.rerere.rikkahub.R
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.data.db.entity.GenMediaEntity
import me.rerere.rikkahub.data.repository.GenMediaRepository
import me.rerere.rikkahub.service.ScheduledMessageWorkSpec
import me.rerere.rikkahub.service.ScheduledMessageWorker
import me.rerere.rikkahub.service.workManagerOrNull
import me.rerere.rikkahub.utils.getImagesDir
import java.time.Instant
import java.io.File
import java.security.MessageDigest
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlin.uuid.Uuid

data class SavedGeneratedToolImage(
    val uri: String,
    val path: String,
    val markdownImage: String,
)

interface GeneratedToolImageSaver {
    suspend fun save(
        item: ImageGenerationItem,
        prompt: String,
        modelName: String,
        index: Int,
    ): SavedGeneratedToolImage
}

data class ScheduledLocalToolMessage(
    val status: String,
    val scheduledAt: String? = null,
    val workName: String? = null,
)

data class LocalToolNotificationSnapshot(
    val packageName: String,
    val title: String,
    val content: String,
    val postTime: Long,
)

interface LocalToolNotificationPlatform {
    fun sendNotification(
        conversationId: Uuid,
        title: String,
        content: String,
    ): String

    fun scheduleMessage(
        assistantId: Uuid,
        conversationId: Uuid,
        reason: String,
        delayMinutes: Long,
    ): ScheduledLocalToolMessage

    fun getRecentNotifications(limit: Int): List<LocalToolNotificationSnapshot>
}

internal object AndroidLocalToolPlatform {
    fun pathExists(path: String): Boolean {
        return File(path).exists()
    }

    fun shortStableHash(value: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString(separator = "") { byte -> "%02x".format(byte) }
            .take(8)
    }
}

// Filter and bound before accessing the notification contents; this helper is pure for JVM tests.
internal fun <T> ownActiveNotificationItems(
    items: Iterable<T>,
    ownPackage: String,
    limit: Int,
    packageName: (T) -> String,
    postedAt: (T) -> Long,
): List<T> = items.asSequence()
    .filter { packageName(it) == ownPackage }
    .sortedByDescending(postedAt)
    .take(limit.coerceIn(1, 20))
    .toList()

class AndroidLocalToolNotificationPlatform(
    private val context: Context,
) : LocalToolNotificationPlatform {
    override fun sendNotification(
        conversationId: Uuid,
        title: String,
        content: String,
    ): String {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "assistant_notification"
        val channel = NotificationChannel(
            channelId,
            "Assistant Notification",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        notificationManager.createNotificationChannel(channel)

        val intent = Intent(context, RouteActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("conversationId", conversationId.toString())
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(content)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        return if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            notificationManager.notify(System.currentTimeMillis().toInt(), notification)
            "success"
        } else {
            "error: permission denied"
        }
    }

    override fun scheduleMessage(
        assistantId: Uuid,
        conversationId: Uuid,
        reason: String,
        delayMinutes: Long,
    ): ScheduledLocalToolMessage {
        return try {
            if (reason.isBlank() || reason.length > ScheduledMessageWorkSpec.MAX_LEGACY_REASON ||
                delayMinutes !in 0..ScheduledMessageWorkSpec.MAX_DELAY_MINUTES)
                return ScheduledLocalToolMessage(status = "error: invalid delay or reminder length")
            val createdAt = System.currentTimeMillis()
            val scheduledAt = createdAt + (delayMinutes * 60 * 1000)
            val uniqueWorkName = ScheduledMessageWorkSpec.buildUniqueWorkName(
                assistantId = assistantId.toString(),
                conversationId = conversationId.toString(),
                reason = reason,
                scheduledAtMillis = scheduledAt,
            )
            val workRequest = androidx.work.OneTimeWorkRequestBuilder<ScheduledMessageWorker>()
                .setInitialDelay(delayMinutes.minutes.toJavaDuration())
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.EXPONENTIAL,
                    30.seconds.toJavaDuration(),
                )
                .setConstraints(
                    androidx.work.Constraints.Builder()
                        .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(
                    ScheduledMessageWorkSpec.buildInputData(
                        assistantId = assistantId.toString(),
                        conversationId = conversationId.toString(),
                        reason = reason,
                        createdAtMillis = createdAt,
                        scheduledAtMillis = scheduledAt,
                    )
                )
                .build()

            val workManager = context.workManagerOrNull()
                ?: return ScheduledLocalToolMessage(status = "error: WorkManager is unavailable")
            workManager.enqueueUniqueWork(
                uniqueWorkName,
                androidx.work.ExistingWorkPolicy.KEEP,
                workRequest,
            )

            ScheduledLocalToolMessage(
                status = "success",
                scheduledAt = Instant.ofEpochMilli(scheduledAt).toString(),
                workName = uniqueWorkName,
            )
        } catch (e: Exception) {
            ScheduledLocalToolMessage(status = "error: ${e.message}")
        }
    }

    override fun getRecentNotifications(limit: Int): List<LocalToolNotificationSnapshot> {
        // NotificationManager returns this application's active notifications, not device history.
        // No NotificationListenerService grant is needed and no other app data is read.
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return emptyList()
        return ownActiveNotificationItems(
            items = manager.activeNotifications.asList(),
            ownPackage = context.packageName,
            limit = limit,
            packageName = { it.packageName },
            postedAt = { it.postTime },
        ).map { item ->
            val extras = item.notification.extras
            LocalToolNotificationSnapshot(
                packageName = context.packageName,
                title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(200),
                content = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().take(1000),
                postTime = item.postTime,
            )
        }
    }
}

class AndroidGeneratedToolImageSaver(
    private val context: Context,
    private val genMediaRepository: GenMediaRepository,
) : GeneratedToolImageSaver {
    override suspend fun save(
        item: ImageGenerationItem,
        prompt: String,
        modelName: String,
        index: Int,
    ): SavedGeneratedToolImage = withContext(Dispatchers.IO) {
        val imagesDir = context.getImagesDir()
        val timestamp = System.currentTimeMillis()
        val imageFile = me.rerere.rikkahub.data.ai.media.storeGeneratedImage(imagesDir, index, item)
        genMediaRepository.insertMedia(
            GenMediaEntity(
                path = "images/${imageFile.name}",
                modelId = modelName,
                prompt = prompt,
                createAt = timestamp,
            )
        )
        val uri = "file://${imageFile.absolutePath}"
        SavedGeneratedToolImage(
            uri = uri,
            path = imageFile.absolutePath,
            markdownImage = "![Generated image]($uri)",
        )
    }
}
