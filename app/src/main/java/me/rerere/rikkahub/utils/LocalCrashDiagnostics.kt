package me.rerere.rikkahub.utils

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import me.rerere.rikkahub.BuildConfig
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/** One local bounded crash report. Never read an exception message, trace file or user record. */
internal object LocalCrashDiagnostics {
    enum class Stage { STARTUP, ROUTE, LANGUAGE, DISPLAY_NAME, NOTIFICATIONS, LOCATION, CAMERA, STORAGE, BATTERY, ONLINE_MAP, NVIDIA_KEY, SUMMARY, HOME }
    @Volatile var stage = Stage.STARTUP
    private const val MAX_CHARS = 8192
    private const val RETENTION_MS = 86_400_000L
    private val handling = AtomicBoolean(false)
    private val symbol = Regex("[A-Za-z0-9_.$<>-]{1,120}")
    private val knownAbis = setOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86", "x86_64", "riscv64")
    internal data class Report(val id: String, val text: String, val epochMs: Long)

    internal fun safeName(value: String) = if (symbol.matches(value)) value else "<unknown>"
    private fun pageSize(): Long = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(-1L)

    internal fun formatFailure(error: Throwable, version: String, versionCode: String,
        api: Int, abi: String, stage: Stage, epochMs: Long, elapsedMs: Long,
        pageBytes: Long = -1L): String = buildString {
        appendLine("Ram Agro AI local Java crash diagnostic")
        appendLine("Recorded epoch ms: $epochMs")
        appendLine("Elapsed realtime ms: $elapsedMs")
        appendLine("Version: ${safeName(version)} build ${safeName(versionCode)}")
        appendLine("Android API: $api")
        appendLine("ABI: ${if (abi in knownAbis) abi else "unknown"}")
        appendLine("Memory page bytes: $pageBytes")
        appendLine("Last stage: ${stage.name}")
        var cause: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        repeat(3) {
            val current = cause ?: return@repeat
            if (!seen.add(current)) { cause = null; return@repeat }
            appendLine("Exception: ${safeName(current.javaClass.name)}")
            current.stackTrace.take(24).forEach { frame ->
                appendLine("  ${safeName(frame.className)}.${safeName(frame.methodName)}:${frame.lineNumber.coerceAtLeast(-1)}")
            }
            cause = current.cause
        }
    }.take(MAX_CHARS)

    internal class RecordingHandler(private val previous: Thread.UncaughtExceptionHandler?,
        private val entered: AtomicBoolean, private val record: (Throwable) -> Unit,
        private val noHandler: () -> Unit) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            try {
                if (entered.compareAndSet(false, true)) runCatching { record(error) }
            } finally {
                if (previous != null) previous.uncaughtException(thread, error) else noHandler()
            }
        }
    }

    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is RecordingHandler) return
        Thread.setDefaultUncaughtExceptionHandler(RecordingHandler(previous, handling, { error ->
            val report = formatFailure(error, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString(),
                Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.firstOrNull().orEmpty(), stage,
                System.currentTimeMillis(), SystemClock.elapsedRealtime(), pageSize())
            writeAtomic(reportPath(context), report)
        }, {
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }))
    }

    private fun reportPath(context: Context) = File(context.noBackupFilesDir, "local-startup-crash-v1.txt")
    private fun ackPath(context: Context) = File(context.noBackupFilesDir, "local-startup-crash-ack-v1.txt")
    private fun writeAtomic(path: File, text: String) {
        val file = AtomicFile(path)
        val output = file.startWrite()
        try {
            output.write(text.toByteArray(StandardCharsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }
    private fun readLimited(path: File): String? = runCatching {
        AtomicFile(path).openRead().use { stream ->
            val bytes = ByteArray(MAX_CHARS * 2 + 1)
            var count = 0
            while (count < bytes.size) {
                val read = stream.read(bytes, count, bytes.size - count)
                if (read <= 0) break
                count += read
            }
            if (count == bytes.size) null else String(bytes, 0, count, StandardCharsets.UTF_8)
        }
    }.getOrNull()
    private fun hash(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun localReport(context: Context): Report? {
        val text = readLimited(reportPath(context)) ?: return null
        if (!text.startsWith("Ram Agro AI local Java crash diagnostic\n")) return null
        val epoch = text.lineSequence().drop(1).firstOrNull()?.removePrefix("Recorded epoch ms: ")?.toLongOrNull() ?: return null
        if (System.currentTimeMillis() - epoch !in 0L..RETENTION_MS) return null
        return Report("local:${hash(text)}", text, epoch)
    }
    private fun osReport(context: Context): Pair<Report, Boolean>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val exit = context.getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(context.packageName, 0, 8)
                ?.filter { it.processName == context.packageName }
                ?.maxByOrNull { it.timestamp } ?: return null
            val now = System.currentTimeMillis()
            if (now - exit.timestamp !in 0L..RETENTION_MS) return null
            val label = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH -> "JAVA_CRASH"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                else -> return null
            }
            val text = "Ram Agro AI local Android exit diagnostic\nReason: $label\nRecorded epoch ms: ${exit.timestamp}\nInstalled version: ${safeName(BuildConfig.VERSION_NAME)} build ${safeName(BuildConfig.VERSION_CODE.toString())}\nAndroid API: ${Build.VERSION.SDK_INT}\nABI: ${Build.SUPPORTED_ABIS.firstOrNull()?.takeIf { it in knownAbis } ?: "unknown"}\nMemory page bytes: ${pageSize()}\nNo Java stack was recorded."
            Report("os:${exit.timestamp}:${exit.reason}", text, exit.timestamp) to (exit.reason == ApplicationExitInfo.REASON_CRASH)
        }.getOrNull()
    }
    fun pending(context: Context): Report? = runCatching {
        val local = localReport(context)
        val os = osReport(context)
        val latest = when {
            local == null -> os?.first
            os == null -> local
            local.epochMs >= os.first.epochMs -> local
            os.second && os.first.epochMs - local.epochMs <= 30_000L -> local
            else -> os.first
        } ?: return null
        latest.takeIf { readLimited(ackPath(context)) != it.id }
    }.getOrNull()
    fun acknowledge(context: Context, report: Report) {
        runCatching { writeAtomic(ackPath(context), report.id) }
    }
}
