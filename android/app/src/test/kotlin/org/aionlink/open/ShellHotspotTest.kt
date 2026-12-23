package org.aionlink.open

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build 158: restart wireless debugging only on hotspot paths. */
class ShellHotspotTest {
    @Test fun restartOnHotspotPaths() {
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.HOTSPOT_ACTIVE))
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.OFF))
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.ON_NO_CONNECTION))
    }
    @Test fun neverRestartWorkingPaths() {
        assertFalse(ShellService.shouldRestartWireless(ShellService.WifiState.CONNECTED))
        assertFalse(ShellService.shouldRestartWireless(ShellService.WifiState.P2P_ACTIVE))
    }
}
