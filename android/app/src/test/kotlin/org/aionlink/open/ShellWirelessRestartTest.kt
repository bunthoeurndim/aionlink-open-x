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
}
