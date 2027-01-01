package org.aionlink.open

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock

/** 210 performance monitor (owner request): shell alive/restarts,
 * mini-app + car video fps/bitrate/encode, frame drops, CPU,
 * memory, temperature/thermal, battery drain, history for
 * diagnostics. GREEN/YELLOW/RED plain status. Read-only:
 * sampling never changes quality. Mini-app fps is the encoder
 * fps while a mini-app is active (the frames the car actually
 * receives); drops = relay-dropped + encoder fps deficit. */
object PerfMonitor {
    @Volatile var miniAppPkg: String? = null
    @Volatile var encodedFrames = 0L
    @Volatile var encodedBytes = 0L
    @Volatile var encodeMsTotal = 0L
    @Volatile var relayReceived = 0L
    @Volatile var relayDrawn = 0L
    @Volatile var videoTargetFps = 30
    @Volatile var videoTargetBitrate = 0

    fun onEncodedFrame(bytes: Int, drainMs: Long) {
        encodedFrames++; encodedBytes += bytes; encodeMsTotal += drainMs
    }

    data class Sample(
        val atMs: Long, val shellAliveSec: Long, val restarts: Int,
        val miniApp: String, val videoFps: Double, val bitrateKbps: Long,
        val encodeMsPerFrame: Double, val drops: Long,
        val cpuPct: Double, val memMb: Long,
        val thermal: Int, val battTempC: Double, val batteryPct: Int,
    ) {
        fun line(): String =
            "t=${java.time.Instant.ofEpochMilli(atMs)} shellAlive=${shellAliveSec}s restarts=$restarts " +
            "miniApp=$miniApp videoFps=${"%.1f".format(videoFps)} bitrate=${bitrateKbps}kbps " +
            "encodeMs=${"%.1f".format(encodeMsPerFrame)} drops=$drops cpu=${"%.0f".format(cpuPct)}% " +
            "mem=${memMb}MB thermal=$thermal battTemp=${battTempC}C battery=$batteryPct%"
    }

    private val history = ArrayDeque<Sample>()
    private var lastSampleAt = 0L
    private var lastFrames = 0L; private var lastBytes = 0L
    private var lastEncodeMs = 0L; private var lastCpuTicks = -1L; private var lastCpuAt = 0L

    private fun cpuTicks(): Long = try {
        val parts = java.io.File("/proc/self/stat").readText().split(" ")
        parts[13].toLong() + parts[14].toLong() // utime+stime (100Hz ticks)
    } catch (_: Exception) { -1 }

    /** Sample at most every 10s; history keeps last 120 (~20min). */
    @Synchronized fun sample(context: Context): Sample? {
        val now = System.currentTimeMillis()
        if (now - lastSampleAt < 10_000 && history.isNotEmpty()) return history.last()
        val dtSec = if (lastSampleAt == 0L) 0.0 else (now - lastSampleAt) / 1000.0
        val fps = if (dtSec > 0) (encodedFrames - lastFrames) / dtSec else 0.0
        val kbps = if (dtSec > 0) ((encodedBytes - lastBytes) * 8 / 1000 / dtSec).toLong() else 0
        val frameDelta = encodedFrames - lastFrames
        val encMs = if (frameDelta > 0) (encodeMsTotal - lastEncodeMs).toDouble() / frameDelta else 0.0
        val ticks = cpuTicks()
        val cpu = if (lastCpuTicks >= 0 && ticks >= 0 && now > lastCpuAt)
            (ticks - lastCpuTicks) * 10.0 / (now - lastCpuAt) * 100 else 0.0
        lastCpuTicks = ticks; lastCpuAt = now
        val pm = context.getSystemService(PowerManager::class.java)
        val thermal = try { pm?.currentThermalStatus ?: -1 } catch (_: Exception) { -1 }
        val batt = try { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Exception) { null }
        val level = batt?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val temp10 = batt?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val mem = try { Debug.getPss() / 1024 } catch (_: Exception) { 0 }
        val drops = (relayReceived - relayDrawn).coerceAtLeast(0)
        val s = Sample(now, ShellService.shellAliveSec(), ShellService.totalRestarts,
            miniAppPkg ?: "none", fps, kbps, encMs, drops, cpu, mem, thermal,
            if (temp10 > 0) temp10 / 10.0 else -1.0, level)
        history.addLast(s); while (history.size > 120) history.removeFirst()
        lastSampleAt = now; lastFrames = encodedFrames; lastBytes = encodedBytes; lastEncodeMs = encodeMsTotal
        return s
    }

    /** Battery drain %/10min from history (negative = charging). */
    @Synchronized fun drainPer10Min(): Double? {
        val first = history.firstOrNull { it.batteryPct >= 0 } ?: return null
        val last = history.lastOrNull { it.batteryPct >= 0 } ?: return null
        val mins = (last.atMs - first.atMs) / 60_000.0
        if (mins < 2) return null
        return (first.batteryPct - last.batteryPct) / mins * 10
    }

    fun status(s: Sample?): String = when {
        s == null || s.shellAliveSec <= 0L -> "RED" // 211 GREEN only shell alive
        s.thermal >= PowerManager.THERMAL_STATUS_SEVERE || s.battTempC >= 45 ||
            (s.miniApp != "none" && s.videoFps in 0.1..14.0) -> "RED"
        s.thermal >= PowerManager.THERMAL_STATUS_MODERATE || s.battTempC >= 40 ||
            s.cpuPct >= 60 || (s.miniApp != "none" && s.videoFps in 14.1..24.0) -> "YELLOW"
        else -> "GREEN"
    }

    /** 213: history copy for graphical UI (bars/sparklines). */
    @Synchronized fun historySnapshot(): List<Sample> = history.toList()

    @Synchronized fun snapshot(context: Context): String {
        val s = sample(context)
        val drain = drainPer10Min()
        val head = "Performance monitor (235): ${status(s)}" +
            (s?.let { " shellAlive=${it.shellAliveSec}s restarts=${it.restarts} holdHeartbeatAge=${ShellService.holdHeartbeatAgeSec()}s " +
                "miniApp=${it.miniApp} miniAppFps=${"%.1f".format(it.videoFps)} frameDrops=${it.drops} " +
                "carVideoFps=${"%.1f".format(it.videoFps)}/${videoTargetFps} bitrate=${it.bitrateKbps}kbps/${videoTargetBitrate / 1000}kbps " +
                "encodeMsPerFrame=${"%.1f".format(it.encodeMsPerFrame)} cpu=${"%.0f".format(it.cpuPct)}% mem=${it.memMb}MB " +
                "temp=${it.battTempC}C thermal=${it.thermal} battery=${it.batteryPct}% " +
                "drainPer10Min=${drain?.let { d -> "%.1f%%".format(d) } ?: "measuring"} pid=${Process.myPid()}" } ?: " no sample yet")
        val hist = history.takeLast(30).joinToString("\n") { "perf ${it.line()}" }
        return head + if (hist.isEmpty()) "" else "\nPerformance history (235, 10s samples):\n$hist"
    }
}

/** 213: metric -> 0..1 bar fraction, pure for JVM tests/UI. */
fun perfFraction(value: Double, max: Double): Float =
    if (max <= 0 || value.isNaN()) 0f else (value / max).toFloat().coerceIn(0f, 1f)
