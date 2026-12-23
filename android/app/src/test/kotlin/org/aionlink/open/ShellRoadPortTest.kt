package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** Build 160: no road-port arm; fast blocker + P2P restart rules. */
class ShellRoadPortTest {
    @Test fun fastBlockerOnlyNoNetwork() {
        assertTrue(ShellService.noNetworkBlocker(ShellService.WifiState.OFF))
        assertTrue(ShellService.noNetworkBlocker(ShellService.WifiState.ON_NO_CONNECTION))
        assertFalse(ShellService.noNetworkBlocker(ShellService.WifiState.CONNECTED))
        assertFalse(ShellService.noNetworkBlocker(ShellService.WifiState.P2P_ACTIVE))
        assertFalse(ShellService.noNetworkBlocker(ShellService.WifiState.HOTSPOT_ACTIVE))
    }
    @Test fun restartOnP2pAndHotspotNeverConnected() {
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.P2P_ACTIVE))
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.HOTSPOT_ACTIVE))
        assertFalse(ShellService.shouldRestartWireless(ShellService.WifiState.CONNECTED))
    }
}
