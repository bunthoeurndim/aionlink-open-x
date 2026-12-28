package org.aionlink.open

import android.content.Context
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Build 144 semi-auto report upload (owner-approved).
 * Save diagnostics tap uploads the same anonymized text; an uncaught
 * crash saves a report that uploads on next start. Queue in
 * filesDir/reports, retried on app start and on each new report.
 * Toggle in Advanced options (default ON) disables all uploading.
 * No location or personal data beyond the existing diagnostics text.
 * The upload key is extractable from the APK; the server caps size
 * (512 KB) and rate (60/hour) and the read key is separate.
 */
object ReportUploader {
    private const val ENDPOINT = "https://reports.bunthoeurn-dim.site/report"
    private const val UPLOAD_KEY = "XBBhUxU_AFntkWj0ux2Xe075Dyl3X_lbLtmnvBplhxM"
    @Volatile private var flushing = false
    @Volatile private var crashHandlerInstalled = false

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences("aionlink_reports", Context.MODE_PRIVATE)
            .getBoolean("enabled", true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences("aionlink_reports", Context.MODE_PRIVATE)
            .edit().putBoolean("enabled", on).apply()
        if (on) flush(context)
    }

    private fun dir(context: Context) = File(context.filesDir, "reports").apply { mkdirs() }

    /** Queue a report and try to upload now (background thread). */
    fun enqueue(context: Context, kind: String, text: String) {
        if (!enabled(context)) return
        try {
            val name = kind + "-" + System.currentTimeMillis() + ".txt"
            File(dir(context), name).writeText(text.take(500_000))
            // Keep at most 10 queued reports, oldest dropped first.
            dir(context).listFiles()?.sortedBy { it.lastModified() }
                ?.dropLast(10)?.forEach { it.delete() }
        } catch (_: Exception) { }
        flush(context)
    }

    fun flush(context: Context) {
        if (flushing || !enabled(context)) return
        val app = context.applicationContext
        Thread {
            flushing = true
            try {
                dir(app).listFiles()?.sortedBy { it.lastModified() }?.forEach { file ->
                    if (upload(file)) file.delete() else return@Thread
                }
            } catch (_: Exception) { } finally { flushing = false }
        }.apply { isDaemon = true; start() }
    }

    /** 202: visible upload status for the explicit Upload
     * diagnostics button (owner request: know the log uploaded,
     * Muse fetches it from reports server for investigation). */
    fun uploadStatus202(state: String, detail: String = ""): String = when (state) {
        "uploading" -> "Uploading diagnostics… please wait"
        "ok" -> "Diagnostics uploaded ✓ $detail — Muse can fetch it from the reports server"
        "queued" -> "Upload failed — diagnostics queued, will retry on next start $detail"
        else -> "Diagnostics upload: $state $detail"
    }

    /** Explicit tap = consent, uploads even if auto toggle OFF.
     * Status callbacks on main thread: uploading -> ok/queued. */
    fun uploadNow(context: Context, kind: String, text: String, onStatus: (String) -> Unit) {
        val app = context.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun post(s: String) { main.post { onStatus(s) } }
        post(uploadStatus202("uploading"))
        Thread {
            val ok = try { uploadBytes(kind, text.take(500_000).toByteArray()) } catch (_: Exception) { false }
            if (ok) post(uploadStatus202("ok", java.time.Instant.now().toString()))
            else {
                // Queue for retry like auto reports (flush needs toggle;
                // explicit queue retries when toggle ON / next upload).
                try { File(dir(app), kind + "-" + System.currentTimeMillis() + ".txt")
                    .writeText(text.take(500_000)) } catch (_: Exception) { }
                post(uploadStatus202("queued"))
            }
        }.apply { isDaemon = true; start() }
    }

    private fun uploadBytes(kind: String, bytes: ByteArray): Boolean {
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 10_000; conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "AionLink/202 Android")
        conn.setRequestProperty("x-upload-key", UPLOAD_KEY)
        conn.setRequestProperty("x-report-kind", kind)
        conn.doOutput = true
        conn.outputStream.use { it.write(bytes) }
        return conn.responseCode in 200..299
    }

    private fun upload(file: File): Boolean = try {
        val kind = file.name.substringBefore('-')
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 10_000; conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "AionLink/144 Android")
        conn.setRequestProperty("x-upload-key", UPLOAD_KEY)
        conn.setRequestProperty("x-report-kind", kind)
        conn.doOutput = true
        conn.outputStream.use { it.write(file.readBytes()) }
        conn.responseCode in 200..299
    } catch (_: Exception) { false }

    /** Save crash report, then chain to the previous handler. */
    fun installCrashHandler(context: Context) {
        if (crashHandlerInstalled) return; crashHandlerInstalled = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = buildString {
                    appendLine("AionLink crash report")
                    // Build 174: crash reports must name the build (the
                    // 2026-12-26 triggerPause crashes had no version).
                    val pkg = try { app.packageManager.getPackageInfo(app.packageName, 0) } catch (_: Exception) { null }
                    @Suppress("DEPRECATION")
                    appendLine("build=" + (pkg?.versionName ?: "?") + " (" + (pkg?.versionCode ?: -1) + ")")
                    appendLine("time=" + java.time.Instant.now())
                    appendLine("device=" + Build.MANUFACTURER + " " + Build.MODEL)
                    appendLine("android=" + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                    appendLine("thread=" + thread.name)
                    appendLine(error.stackTraceToString())
                }
                if (enabled(app)) {
                    // Dedupe: same stack already queued (double upload seen 2026-12-23).
                    val stack = error.stackTraceToString()
                    val dup = dir(app).listFiles()?.any {
                        try { it.readText().contains(stack.take(500)) } catch (_: Exception) { false }
                    } == true
                    if (!dup) File(dir(app), "crash-" + System.currentTimeMillis() + ".txt")
                        .writeText(text.take(500_000))
                }
            } catch (_: Exception) { }
            previous?.uncaughtException(thread, error)
        }
    }
}
