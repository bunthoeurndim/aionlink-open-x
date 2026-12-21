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
import android.sun.security.tools.keytool.CertAndKeyGen
import android.sun.security.x509.X500Name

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
            val cakg = CertAndKeyGen("RSA", "SHA512withRSA", null)
            cakg.generate(2048)
            val cert = cakg.getSelfCertificate(
                X500Name("CN=AionLinkOpen"), 10L * 365 * 24 * 3600)
            keyFile.writeBytes(cakg.privateKey.encoded)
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

    /** Auto-discover adbd (TLS connect), connect, run `id`, report output. */
    fun connectAndProbe(context: Context, onResult: (String) -> Unit) {
        Thread {
            val msg = try {
                val m = manager(context)
                if (!m.isConnected) {
                    val ok = m.autoConnect(context.applicationContext, 15000)
                    if (!ok) throw IllegalStateException("autoConnect returned false (wireless debugging on? paired?)")
                }
                val stream = m.openStream("shell:id; echo ---; id -u")
                val out = stream.openInputStream().bufferedReader().readText().trim()
                "Shell spike id: $out"
            } catch (e: Exception) { "Shell spike connect FAILED: ${e.javaClass.simpleName}: ${e.message}" }
            onResult(msg)
        }.apply { isDaemon = true; name = "shell-spike-connect" }.start()
    }
}
