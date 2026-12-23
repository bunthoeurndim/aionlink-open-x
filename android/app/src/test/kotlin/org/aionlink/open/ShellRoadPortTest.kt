package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** Build 159: road port arming is per-boot; P2P restart allowed. */
class ShellRoadPortTest {
    @Test fun armedOnlySameBoot() {
        assertTrue(ShellService.isArmed(7, 7))
        assertFalse(ShellService.isArmed(6, 7)) // reboot reset
        assertFalse(ShellService.isArmed(-1, 7)) // never armed
    }
    @Test fun restartOnP2pAndHotspotNeverConnected() {
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.P2P_ACTIVE))
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.HOTSPOT_ACTIVE))
        assertFalse(ShellService.shouldRestartWireless(ShellService.WifiState.CONNECTED))
    }
}
