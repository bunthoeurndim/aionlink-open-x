package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Simulates the P2P / hotspot adb_wifi_enabled toggle sequence on JVM. */
class ShellWirelessRestartTest {

    @Test
    fun onDoneRunsOnlyAfterAdbWifiIsRestoredToOne() {
        val events = mutableListOf<String>()
        var adbWifi = 1

        ShellService.toggleWirelessDebugging(
            alreadyRunning = false,
            readEnabled = { adbWifi },
            writeEnabled = { v -> adbWifi = v; events += "write:$v" },
            sleepMs = { ms -> events += "sleep:$ms"; assertEquals(0, adbWifi) },
            spawn = { block -> block() },
            logMsg = {},
            why = "car P2P connected, shell not ready",
            onDone = { events += "onDone:adb=$adbWifi" },
        )

        assertEquals(listOf("write:0", "sleep:1500", "write:1", "onDone:adb=1"), events)
    }

    @Test
    fun skipsToggleWhenAlreadyRunningOrDisabled() {
        val writes = mutableListOf<Int>()
        var doneCount = 0

        ShellService.toggleWirelessDebugging(
            alreadyRunning = true,
            readEnabled = { 1 },
            writeEnabled = { writes += it },
            logMsg = {},
            why = "running",
            onDone = { doneCount++ },
        )
        ShellService.toggleWirelessDebugging(
            alreadyRunning = false,
            readEnabled = { 0 },
            writeEnabled = { writes += it },
            logMsg = {},
            why = "disabled",
            onDone = { doneCount++ },
        )

        assertTrue(writes.isEmpty())
        assertEquals(2, doneCount)
    }

    @Test
    fun onDoneStillFiresIfWriteThrows() {
        var done = false
        var sawError = false

        ShellService.toggleWirelessDebugging(
            alreadyRunning = false,
            readEnabled = { 1 },
            writeEnabled = { v -> if (v == 1) throw SecurityException("denied") },
            sleepMs = {},
            spawn = { block -> block() },
            logMsg = { if (it.contains("FAILED")) sawError = true },
            why = "car P2P",
            onDone = { done = true },
        )

        assertTrue(sawError)
        assertTrue(done)
        assertFalse(ShellService.isRunning())
    }

    @Test
    fun restartingFlagTracksToggleWindowAndResetsOnError() {
        val seen = mutableListOf<Boolean>()
        var adbWifi = 1

        ShellService.toggleWirelessDebugging(
            alreadyRunning = false,
            readEnabled = { adbWifi },
            writeEnabled = { v -> adbWifi = v },
            sleepMs = { assertEquals(listOf(true), seen) },
            spawn = { block -> block() },
            logMsg = {},
            onRestartingChanged = { seen += it },
            why = "car P2P connected, shell not ready",
            onDone = { assertEquals(listOf(true, false), seen) },
        )
        assertEquals(listOf(true, false), seen)

        val errSeen = mutableListOf<Boolean>()
        ShellService.toggleWirelessDebugging(
            alreadyRunning = false,
            readEnabled = { 1 },
            writeEnabled = { v -> if (v == 0) throw SecurityException("denied") },
            onRestartingChanged = { errSeen += it },
            logMsg = {},
            why = "car P2P",
            onDone = {},
        )
        assertEquals(listOf(true, false), errSeen)
    }

    @Test
    fun activeP2pInterfaceRequiresUpAndRoutableIpv4() {
        val siteLocal = java.net.InetAddress.getByName("192.168.49.10") as java.net.Inet4Address
        val loopback = java.net.InetAddress.getByName("127.0.0.1") as java.net.Inet4Address
        val linkLocal = java.net.InetAddress.getByName("169.254.1.2") as java.net.Inet4Address

        assertTrue(ShellService.isActiveP2pInterface("p2p-wlan0-0", true, listOf(siteLocal)))
        assertFalse(ShellService.isActiveP2pInterface("p2p0", true, emptyList()))
        assertFalse(ShellService.isActiveP2pInterface("p2p0", true, listOf(loopback)))
        assertFalse(ShellService.isActiveP2pInterface("p2p0", true, listOf(linkLocal)))
        assertFalse(ShellService.isActiveP2pInterface("p2p-wlan0-0", false, listOf(siteLocal)))
        assertFalse(ShellService.isActiveP2pInterface("wlan0", true, listOf(siteLocal)))
        assertTrue(ShellService.isActiveP2pInterface("wlan_p2p", true, listOf(siteLocal), verifiedName = "wlan_p2p"))
    }
}
