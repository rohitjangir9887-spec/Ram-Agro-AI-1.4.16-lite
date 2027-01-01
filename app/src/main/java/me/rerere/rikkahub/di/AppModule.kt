package me.rerere.rikkahub.di

import com.google.firebase.Firebase
import com.google.firebase.crashlytics.crashlytics
import me.rerere.rikkahub.data.config.AppRemoteConfig
import kotlinx.serialization.json.Json
import me.rerere.highlight.Highlighter
import me.rerere.highlight.android.AndroidHighlighter
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.ai.AILoggingManager
import me.rerere.rikkahub.data.ai.tools.LocalTools
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.utils.EmojiData
import me.rerere.rikkahub.utils.EmojiUtils
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.UpdateChecker
import me.rerere.rikkahub.utils.AppReleaseChecker
import me.rerere.common.platform.android.OkHttpPlatformHttpClient
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import me.rerere.rikkahub.web.WebServerManager
import me.rerere.tts.provider.android.TTSManager
import org.koin.dsl.module
import org.koin.android.ext.koin.androidContext

val appModule = module {
    single<Json> { JsonInstant }
    single { me.rerere.rikkahub.phoneuse.PhoneUseManager() }

    single {
        val providers = get<me.rerere.ai.provider.ProviderManager>()
        me.rerere.rikkahub.ui.hooks.ProviderUsageRepository(get<AppScope>(),
            fetch = { providers.getProviderByType(it).getUsage(it) })
    }

    single<Highlighter> {
        AndroidHighlighter(get())
    }

    single {
        val repo = get<me.rerere.rikkahub.data.repository.ConversationRepository>()
        LocalTools(get(), get(), get(), get(), get(), phoneUseManager = get(),
            hasSavedConversation = { id, assistant -> repo.hasSavedTaskConversation(id, assistant) })
    }

    single {
        UpdateChecker(get())
    }

    single {
        // Isolated, anonymous release metadata transport; no AI credentials, redirects or logging.
        val prefs = androidContext().getSharedPreferences("app_release_readiness", android.content.Context.MODE_PRIVATE)
        val releaseClient = OkHttpClient.Builder()
            .connectTimeout(8L, TimeUnit.SECONDS)
            .readTimeout(8L, TimeUnit.SECONDS)
            .callTimeout(10L, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        AppReleaseChecker(
            client = OkHttpPlatformHttpClient(releaseClient),
            installedVersionCode = me.rerere.rikkahub.BuildConfig.VERSION_CODE.toString().toIntOrNull() ?: Int.MAX_VALUE,
            deviceAbis = android.os.Build.SUPPORTED_ABIS.toList(),
            readLastAutomaticAttempt = { prefs.getLong("last_auto_attempt", 0L) },
            writeLastAutomaticAttempt = { prefs.edit().putLong("last_auto_attempt", it).apply() },
        )
    }

    single {
        AppScope()
    }

    single { me.rerere.rikkahub.service.nvidia.NvidiaModelHealthService(get(), get(), get()) }

    single<EmojiData> {
        EmojiUtils.loadEmoji(get())
    }

    single {
        TTSManager(get())
    }

    single {
        Firebase.crashlytics
    }

    single {
        AppRemoteConfig(androidContext())
    }

    single {
        AILoggingManager()
    }

    single {
        ChatService(
            context = get(),
            appScope = get(),
            settingsStore = get(),
            conversationRepo = get(),
            chatAttachmentRepository = get(),
            memoryRepository = get(),
            generationHandler = get(),
            templateTransformer = get(),
            providerManager = get(),
            localTools = get(),
            workspaceRepository = get(),
            mcpManager = get(),
            platformHttpClient = get(),
        )
    }

    single {
        WebServerManager(
            context = get(),
            appScope = get(),
            chatService = get(),
            conversationRepo = get(),
            settingsStore = get(),
        )
    }
}
