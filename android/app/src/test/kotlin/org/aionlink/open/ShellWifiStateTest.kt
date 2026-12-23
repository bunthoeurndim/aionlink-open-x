package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Test

/** Build 155: Wi-Fi on but unconnected must fall back to hotspot. */
class ShellWifiStateTest {
    @Test fun wifiOffNoNetworks() =
        assertEquals(ShellService.WifiState.OFF, ShellService.classifyWifi(false, emptyList(), false))
    @Test fun wifiOnUnconnected() =
        assertEquals(ShellService.WifiState.ON_NO_CONNECTION, ShellService.classifyWifi(true, emptyList(), false))
    @Test fun wifiConnected() =
        assertEquals(ShellService.WifiState.CONNECTED, ShellService.classifyWifi(true, listOf("wlan0"), false))
    @Test fun carP2pActive() =
        assertEquals(ShellService.WifiState.P2P_ACTIVE, ShellService.classifyWifi(true, listOf("p2p-wlan0-0"), false))
    @Test fun hotspotActive() =
        assertEquals(ShellService.WifiState.HOTSPOT_ACTIVE, ShellService.classifyWifi(true, emptyList(), true))
}
