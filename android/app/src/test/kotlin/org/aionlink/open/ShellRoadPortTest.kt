package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** Build 165: no wireless restart or 50s ADB retry on P2P_ACTIVE alone. */
class ShellRoadPortTest {
    @Test fun fastBlockerIncludesNoRealWifiAndP2pOnly() {
        assertTrue(ShellService.noNetworkBlocker(ShellService.WifiState.OFF))
        assertTrue(ShellService.noNetworkBlocker(ShellService.WifiState.ON_NO_CONNECTION))
        assertTrue(ShellService.noNetworkBlocker(ShellService.WifiState.P2P_ACTIVE))
        assertFalse(ShellService.noNetworkBlocker(ShellService.WifiState.CONNECTED))
        assertFalse(ShellService.noNetworkBlocker(ShellService.WifiState.HOTSPOT_ACTIVE))
    }
    @Test fun restartOnlyOnHotspotNeverP2pOrConnected() {
        assertFalse(ShellService.shouldRestartWireless(ShellService.WifiState.P2P_ACTIVE))
        assertTrue(ShellService.shouldRestartWireless(ShellService.WifiState.HOTSPOT_ACTIVE))
        assertFalse(ShellService.shouldRestartWireless(ShellService.WifiState.CONNECTED))
    }
}
