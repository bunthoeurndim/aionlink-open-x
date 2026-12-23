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

    private val execRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Auto-discover adbd (TLS connect), connect, run command.
     * Build 158: single-flight + discovery retries. After a hotspot
     * start + wireless-debugging restart, adbd needs seconds to
     * re-advertise via mDNS; one 15s attempt raced it and every
     * re-exec spawned a competing thread. Now: one exec at a time,
     * up to 3 discovery attempts, each logged. */
    fun exec(context: Context, command: String) {
        if (!execRunning.compareAndSet(false, true)) {
            ShellService.log("Shell adb exec skipped: discovery already running"); return
        }
        Thread {
            try {
                val m = manager(context)
                if (!m.isConnected) {
                    var ok = false
                    for (attempt in 1..3) {
                        try {
                            ok = m.autoConnect(context.applicationContext, 12000)
                        } catch (e: Exception) {
                            ShellService.log("Shell adb discovery attempt $attempt/3 FAILED ${e.javaClass.simpleName}: ${e.message}")
                            if (attempt == 3) throw e
                        }
                        ShellService.log("Shell adb discovery attempt $attempt/3 autoConnect=$ok connected=${m.isConnected}")
                        if (ok && m.isConnected) break
                        if (attempt < 3) Thread.sleep(3000)
                    }
                    adbConnected = ok && m.isConnected
                    lastExecDetail = "adb autoConnect(mDNS TLS)=$ok connected=${m.isConnected}"
                    if (!adbConnected) { ShellService.log("Shell $lastExecDetail"); return@Thread }
                } else { adbConnected = true; lastExecDetail = "adb already connected" }
                m.openStream("shell:$command")
                authFailed = false
                lastExecDetail += " stream opened"
                ShellService.log("Shell $lastExecDetail")
            } catch (e: Exception) {
                adbConnected = false
                val msg = "${e.javaClass.simpleName}: ${e.message}"
                authFailed = msg.contains("auth", true) || msg.contains("pair", true) ||
                    msg.contains("unauthorized", true) || msg.contains("certificate", true)
                lastExecDetail = "adb FAILED $msg authFailed=$authFailed"
                ShellService.log("Shell $lastExecDetail")
            } finally { execRunning.set(false) }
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
