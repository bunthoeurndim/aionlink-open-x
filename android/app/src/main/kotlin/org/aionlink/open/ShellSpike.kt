package org.aionlink.open

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Random
import android.sun.security.x509.AlgorithmId
import android.sun.security.x509.CertificateAlgorithmId
import android.sun.security.x509.CertificateExtensions
import android.sun.security.x509.CertificateIssuerName
import android.sun.security.x509.CertificateSerialNumber
import android.sun.security.x509.CertificateSubjectName
import android.sun.security.x509.CertificateValidity
import android.sun.security.x509.CertificateVersion
import android.sun.security.x509.CertificateX509Key
import android.sun.security.x509.KeyIdentifier
import android.sun.security.x509.PrivateKeyUsageExtension
import android.sun.security.x509.SubjectKeyIdentifierExtension
import android.sun.security.x509.X500Name
import android.sun.security.x509.X509CertImpl
import android.sun.security.x509.X509CertInfo

/**
 * Embedded-shell spike (branch embedded-shell, phase 1).
 * Pairs AionLink itself with the phone's wireless-debugging adbd,
 * connects, and runs `id` to prove shell uid — no Shizuku app.
 * Key/cert live in app-private storage, never logged.
 */
object ShellSpike {
    private class Manager(context: Context) : AbsAdbConnectionManager() {
        private val dir = File(context.filesDir, "shell-spike").apply { mkdirs() }
        private val keyFile = File(dir, "adbkey.pk8")
        private val certFile = File(dir, "adbkey.cert")
        private val privateKey: PrivateKey
        private val certificate: Certificate

        init {
            setApi(Build.VERSION.SDK_INT)
            setTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            if (!keyFile.exists() || !certFile.exists()) generate()
            privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            certificate = certFile.inputStream().use {
                CertificateFactory.getInstance("X.509").generateCertificate(it)
            }
        }

        private fun generate() {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom.getInstance("SHA1PRNG"))
            val kp = kpg.generateKeyPair()
            val algorithm = "SHA512withRSA"
            val notBefore = java.util.Date()
            val notAfter = java.util.Date(notBefore.time + 10L * 365 * 24 * 3600 * 1000)
            val extensions = CertificateExtensions()
            extensions.set("SubjectKeyIdentifier", SubjectKeyIdentifierExtension(
                KeyIdentifier(kp.public).identifier))
            val x500 = X500Name("CN=AionLinkOpen")
            extensions.set("PrivateKeyUsage", PrivateKeyUsageExtension(notBefore, notAfter))
            val info = X509CertInfo()
            info.set("version", CertificateVersion(2))
            info.set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
            info.set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(algorithm)))
            info.set("subject", CertificateSubjectName(x500))
            info.set("key", CertificateX509Key(kp.public))
            info.set("validity", CertificateValidity(notBefore, notAfter))
            info.set("issuer", CertificateIssuerName(x500))
            info.set("extensions", extensions)
            val cert = X509CertImpl(info)
            cert.sign(kp.private, algorithm)
            keyFile.writeBytes(kp.private.encoded)
            certFile.writeBytes(cert.encoded)
        }

        override fun getPrivateKey(): PrivateKey = privateKey
        override fun getCertificate(): Certificate = certificate
        override fun getDeviceName(): String = "AionLinkOpen"
    }

    @Volatile private var manager: Manager? = null
    private fun manager(context: Context): Manager =
        manager ?: synchronized(this) { manager ?: Manager(context.applicationContext).also { manager = it } }
    // 205: serialize ADB use. Concurrent exec/reset used to close
    // each other's streams (188 family); retries now fresh safely.
    private val adbLock = java.util.concurrent.locks.ReentrantLock()
    /** 205: drop stale manager so next attempt does fresh mDNS
     * rediscovery + TLS connect. 204 retries reused a dead
     * connection: Stream closed x3, PORT_NOT_FOUND, Wi-Fi OK. */
    fun resetManager(reason: String) {
        if (ShellService.isRunning()) { ShellService.log("Shell ADB reset skipped: shell running, protected (205)"); return }
        synchronized(this) {
            try { manager?.javaClass?.methods?.firstOrNull { it.name == "disconnect" && it.parameterTypes.isEmpty() }
                ?.invoke(manager) } catch (_: Exception) {}
            manager = null
        }
        adbConnected = null
        ShellService.log("Shell ADB fresh rediscovery next attempt: manager reset ($reason, 205)")
    }
    private fun readStream(m: Manager, command: String): String {
        // Incremental read: output received before Stream closed
        // is kept (readText assignment lost it all on throw).
        val sb = StringBuilder()
        try {
            m.openStream("shell:$command").openInputStream().bufferedReader().forEachLine { sb.appendLine(it) }
        } catch (e: Exception) {
            if (sb.isEmpty()) throw e
            ShellService.log("Shell exec stream closed, kept output: ${sb.toString().take(200)}")
        }
        return sb.toString().trim()
    }

    /** Pair with the pairing port + 6-digit code from Wireless debugging settings. */
    fun pair(context: Context, port: Int, code: String, onResult: (String) -> Unit) {
        Thread {
            val msg = try {
                val ok = manager(context).pair("127.0.0.1", port, code)
                if (ok) "Shell spike: paired OK" else "Shell spike: pairing returned false"
            } catch (e: Exception) { "Shell spike pair FAILED: ${e.javaClass.simpleName}: ${e.message}" }
            onResult(msg)
        }.apply { isDaemon = true; name = "shell-spike-pair" }.start()
    }

    /** Build 157: last ADB discovery/connect result, never silent.
     * exec used to swallow every exception, so binder timeouts gave
     * no clue whether adbd was unpaired, undiscovered or unreachable. */
    @Volatile var lastExecDetail: String = "adb: not tried yet"
    @Volatile var adbConnected: Boolean? = null
    @Volatile var authFailed: Boolean = false

    /** Pairing key presence (validity itself is only proven by a
     * successful authenticated connect; authFailed records that). */
    fun keyState(context: Context): String {
        val dir = File(context.filesDir, "shell-spike")
        val k = File(dir, "adbkey.pk8"); val c = File(dir, "adbkey.cert")
        return when {
            !k.exists() || !c.exists() -> "absent"
            k.length() == 0L || c.length() == 0L -> "empty"
            else -> "present"
        }
    }

    private fun ensureConnected(context: Context, m: Manager): Boolean {
        if (m.isConnected) { adbConnected = true; lastExecDetail = "adb already connected"; return true }
        var ok = m.autoConnect(context.applicationContext, 15000)
        if (!ok) { // 205: one fresh-manager rediscovery retry
            resetManager("autoConnect false")
            val fresh = manager(context)
            ok = fresh.autoConnect(context.applicationContext, 15000)
            ShellService.log("Shell ADB rediscovery retry ok=$ok connected=${fresh.isConnected} (205)")
        }
        adbConnected = ok
        lastExecDetail = "adb autoConnect(mDNS TLS)=$ok connected=${manager?.isConnected}"
        if (!ok) ShellService.log("Shell $lastExecDetail")
        return ok
    }

    fun failureDetail(e: Throwable): String {
        val chain=generateSequence(e){it.cause}.take(4).joinToString(" <- "){ "${it.javaClass.name}: ${it.message}" }
        val top=e.stackTrace.firstOrNull()?.let{" at ${it.className}.${it.methodName}:${it.lineNumber}"} ?: ""
        return chain+top
    }
    private fun noteFailure(e: Exception) {
        adbConnected = false
        val msg = failureDetail(e)
        authFailed = msg.contains("auth", true) || msg.contains("pair", true) ||
            msg.contains("unauthorized", true) || msg.contains("certificate", true)
        lastExecDetail = "adb FAILED $msg authFailed=$authFailed"
        ShellService.log("Shell $lastExecDetail")
        // Stale connection: drop it so next attempt reconnects —
        // 197: never disconnect while shell is running; the shell
        // child may be tied to the adbd session and die with it.
        resetManager("failure: ${e.javaClass.simpleName}"); adbConnected = false
    }

    // Build 194: tcpip pin + loopback exec REMOVED (pin-arm killed binder).

    /** Run command, return output (null on failure). Blocking but
     * BOUNDED (202): 201 survival test hung forever in readText()
     * (stream never EOF), no variant result, finally never ran.
     * Timeout returns null so callers always finish. */
    fun execSync(context: Context, command: String, timeoutMs: Long = 30_000): String? {
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r).apply { isDaemon = true; name = "shell-exec-sync" } }
        return try {
            pool.submit(java.util.concurrent.Callable { execSyncInner(context, command) })
                .get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            ShellService.log("Shell execSync TIMEOUT ${timeoutMs}ms cmd=${command.take(80)} (202 bounded)")
            lastExecDetail = "adb execSync timeout ${timeoutMs}ms (202)"
            null
        } catch (e: Exception) { noteFailure(e); null }
        finally { pool.shutdownNow() }
    }

    private fun execSyncInner(context: Context, command: String): String? {
        adbLock.lock()
        try {
            for (attempt in 1..2) {
                try {
                    val m = manager(context)
                    if (!ensureConnected(context, m)) return null
                    val out = readStream(manager(context), command)
                    authFailed = false; return out
                } catch (e: Exception) {
                    noteFailure(e) // resets manager (205)
                    if (attempt == 2) return null
                    ShellService.log("Shell execSync fresh rediscovery retry 2/2 (205)")
                }
            }
            return null
        } finally { adbLock.unlock() }
    }

    private val activeExecs = java.util.concurrent.atomic.AtomicInteger(0)
    fun isExecRunning(): Boolean = activeExecs.get() > 0

    /** Auto-discover adbd (TLS connect), connect, run command. */
    fun exec(context: Context, command: String) = exec(context, command) { _, _ -> }
    fun exec(context: Context, command: String, onDone: (Boolean, String) -> Unit) {
        activeExecs.incrementAndGet()
        Thread {
            var doneOk = false; var doneOut = ""
            adbLock.lock()
            try {
                for (attempt in 1..2) {
                    try {
                        val m = manager(context)
                        if (!ensureConnected(context, m)) break
                        val out = readStream(manager(context), command)
                        authFailed = false
                        lastExecDetail += " stream opened"
                        ShellService.log("Shell exec output: ${out.take(300).ifEmpty { "(empty)" }}")
                        doneOk = out.isNotEmpty(); doneOut = out; break
                    } catch (e: Exception) {
                        noteFailure(e) // resets manager (205)
                        if (attempt < 2) ShellService.log("Shell exec fresh rediscovery retry 2/2 (205)")
                    }
                }
            } finally { adbLock.unlock(); activeExecs.decrementAndGet(); onDone(doneOk, doneOut) }
        }.apply { isDaemon = true }.start()
    }

    fun connectAndProbe(context: Context, onResult: (String) -> Unit) {
        Thread {
            var msg = ""
            var last: Exception? = null
            for (attempt in 1..5) {
                try {
                    Thread.sleep(if (attempt == 1) 2000 else 3000)
                    adbLock.lock()
                    try {
                        if (attempt > 1) resetManager("probe retry $attempt")
                        val m = manager(context)
                        if (!ensureConnected(context, m)) throw IllegalStateException("autoConnect returned false")
                        val out = readStream(manager(context), "id")
                        if (out.isEmpty()) throw IllegalStateException("empty id output")
                        msg = "Shell spike id: $out"; last = null
                    } finally { adbLock.unlock() }
                    break
                } catch (e: Exception) { last = e; noteFailure(e) }
            }
            if (last != null) msg = "Shell spike connect FAILED after retries: ${last.javaClass.simpleName}: ${last.message}"
            onResult(msg)
        }.apply { isDaemon = true; name = "shell-spike-connect" }.start()
    }
}
