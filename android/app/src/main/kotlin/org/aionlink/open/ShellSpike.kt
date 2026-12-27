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
    // Build188 diag31 root: concurrent execLoopback calls (pin thread,
    // startInner, waiter retries every 4s) each disconnected the SHARED
    // manager singleton mid-read -> every attempt IOException:Stream
    // closed, pin cleared, Preview/car degraded. Serialize all ADB
    // exec paths on one lock; dedupe loopback while one is in flight.
    private val adbLock = java.util.concurrent.locks.ReentrantLock()
    private val loopbackInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Tolerant stream read: libadb throws IOException("Stream closed")
     * when adbd sends CLSE after output (detached echo). Output already
     * received is proof the command ran; never throw it away. */
    fun readStreamTolerant(input: java.io.InputStream): String {
        val buf = java.io.ByteArrayOutputStream(); val chunk = ByteArray(4096)
        try { while (true) { val n = input.read(chunk); if (n <= 0) break; buf.write(chunk, 0, n) } }
        catch (e: java.io.IOException) {
            if (buf.size() == 0) throw e
            ShellService.log("Shell stream closed after ${buf.size()} bytes output (accepted)")
        }
        return buf.toString(Charsets.UTF_8.name()).trim()
    }
    private fun manager(context: Context): Manager =
        manager ?: synchronized(this) { manager ?: Manager(context.applicationContext).also { manager = it } }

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
    /** Build189: full last loopback output for launch-log dump. */
    @Volatile var lastLoopbackOutput: String = ""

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
        val ok = m.autoConnect(context.applicationContext, 15000)
        adbConnected = ok
        lastExecDetail = "adb autoConnect(mDNS TLS)=$ok connected=${m.isConnected}"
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
        // Stale connection: drop it so next attempt reconnects.
        try { manager?.javaClass?.methods?.firstOrNull { it.name == "disconnect" && it.parameterTypes.isEmpty() }
            ?.invoke(manager) } catch (_: Exception) {}
    }

    /** Build 169: adb tcpip equivalent over own paired connection.
     * Restarts adbd listening on TCP port (wildcard incl loopback).
     * Returns adbd reply; connection drops as adbd restarts. */
    fun tcpipPin(context: Context, port: Int): String? = try {
        val m = manager(context)
        if (!ensureConnected(context, m)) null
        else {
            val out = try { m.openStream("tcpip:$port").openInputStream().bufferedReader().readText().trim() }
                      catch (e: Exception) { "stream closed (${e.javaClass.simpleName})" }
            lastExecDetail = "adb tcpip:$port reply=$out"; ShellService.log("Shell $lastExecDetail"); out
        }
    } catch (e: Exception) { noteFailure(e); null }

    /** Build 169: exec via pinned loopback TCP port, no mDNS/Wi-Fi. */
    fun execLoopback(context: Context, port: Int, command: String, timeoutMs: Long = 45000): Boolean {
        if (!loopbackInFlight.compareAndSet(false, true)) {
            ShellService.log("Shell watchdog loopback exec already in flight, deduped")
            return true
        }
        // Build189 emulator: adbd connect/read can hang unbounded
        // (auth wait) -> loopback calls never completed, assert
        // timeout. Bound whole call; on timeout disconnect manager
        // to unblock socket read, return false (retry via waiter).
        val fut = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r).apply { isDaemon = true; name = "shell-loopback" } }
            .submit<Boolean> { execLoopbackInner(context, port, command) }
        return try { fut.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
        catch (e: java.util.concurrent.TimeoutException) {
            ShellService.log("Shell watchdog loopback exec timeout ${timeoutMs}ms port=$port")
            lastExecDetail = "adb loopback timeout ${timeoutMs}ms port=$port"
            synchronized(this) { try { manager?.disconnect() } catch (_: Exception) {}; manager = null }
            fut.cancel(true); false
        } catch (e: Exception) { lastExecDetail = "adb loopback FAILED ${e.message}"; false }
    }
    private fun execLoopbackInner(context: Context, port: Int, command: String): Boolean {
        activeExecs.incrementAndGet()
        adbLock.lock()
        try {
            for (attempt in 1..5) {
                try {
                    synchronized(this) { try { manager?.disconnect() } catch (_: Exception) {}; manager = null }
                    val m = manager(context)
                    val ok = m.connect("127.0.0.1", port)
                    adbConnected = ok
                    lastExecDetail = "adb loopback 127.0.0.1:$port attempt=$attempt connect=$ok"
                    ShellService.log("Shell watchdog $lastExecDetail")
                    if (ok) {
                        val out = readStreamTolerant(m.openStream("shell:$command").openInputStream())
                        authFailed = false; lastLoopbackOutput = out
                        ShellService.log("Shell watchdog loopback exec output: ${out.take(120)}")
                        return true }
                } catch (e: Exception) {
                    val cause = generateSequence(e as Throwable) { it.cause }.joinToString(" <- ") { "${it.javaClass.simpleName}:${it.message}" }
                    lastExecDetail = "adb loopback attempt=$attempt FAILED $cause"
                    ShellService.log("Shell watchdog $lastExecDetail")
                    synchronized(this) { manager = null }
                }
                if (attempt < 5) Thread.sleep(2000L * attempt)
            }
            return false
        } finally { adbLock.unlock(); activeExecs.decrementAndGet(); loopbackInFlight.set(false) }
    }

    /** Run command, return output (null on failure). Blocking. */
    fun execSync(context: Context, command: String): String? = try {
        val m = manager(context)
        if (!ensureConnected(context, m)) null
        else {
            val out = readStreamTolerant(m.openStream("shell:$command").openInputStream())
            authFailed = false; out
        }
    } catch (e: Exception) { noteFailure(e); null }

    private val activeExecs = java.util.concurrent.atomic.AtomicInteger(0)
    fun isExecRunning(): Boolean = activeExecs.get() > 0

    /** Auto-discover adbd (TLS connect), connect, run command. */
    fun exec(context: Context, command: String) {
        activeExecs.incrementAndGet()
        Thread {
            try {
                val m = manager(context)
                if (!ensureConnected(context, m)) return@Thread
                // Build189 diag32: spike reads stream to EOF and
                // works; exec opened stream and never read it.
                // Read tolerant like spike, log output.
                val out = readStreamTolerant(m.openStream("shell:$command").openInputStream())
                authFailed = false
                lastExecDetail += " stream read"
                ShellService.log("Shell exec output: ${out.take(200)}")
            } catch (e: Exception) { noteFailure(e) }
            finally { activeExecs.decrementAndGet() }
        }.apply { isDaemon = true }.start()
    }

    fun connectAndProbe(context: Context, onResult: (String) -> Unit) {
        Thread {
            var msg = ""
            var last: Exception? = null
            for (attempt in 1..5) {
                try {
                    Thread.sleep(if (attempt == 1) 2000 else 3000)
                    val m = manager(context)
                    if (!m.isConnected) {
                        val ok = m.autoConnect(context.applicationContext, 15000)
                        if (!ok) throw IllegalStateException("autoConnect returned false")
                    }
                    val stream = m.openStream("shell:id")
                    val out = stream.openInputStream().bufferedReader().readText().trim()
                    if (out.isEmpty()) throw IllegalStateException("empty id output")
                    msg = "Shell spike id: $out"; last = null; break
                } catch (e: Exception) { last = e }
            }
            if (last != null) msg = "Shell spike connect FAILED after retries: ${last.javaClass.simpleName}: ${last.message}"
            onResult(msg)
        }.apply { isDaemon = true; name = "shell-spike-connect" }.start()
    }
}
