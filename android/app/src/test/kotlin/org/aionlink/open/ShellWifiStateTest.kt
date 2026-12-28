package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Test

/** Build 156: p2p interface alone is NOT a car session. */
class ShellWifiStateTest {
    @Test fun wifiOff() = assertEquals(ShellService.WifiState.OFF, ShellService.classifyWifi(false,false,false,false))
    @Test fun wifiOnUnconnected() = assertEquals(ShellService.WifiState.ON_NO_CONNECTION, ShellService.classifyWifi(true,false,false,false))
    @Test fun wifiConnected() = assertEquals(ShellService.WifiState.CONNECTED, ShellService.classifyWifi(true,true,false,false))
    @Test fun carP2pWithIp() = assertEquals(ShellService.WifiState.P2P_ACTIVE, ShellService.classifyWifi(true,false,true,false))
    @Test fun hotspotActive() = assertEquals(ShellService.WifiState.HOTSPOT_ACTIVE, ShellService.classifyWifi(true,false,false,true))
    @Test fun connectedBeatsP2p207() = assertEquals(ShellService.WifiState.CONNECTED, ShellService.classifyWifi(true,true,true,false)) // 207 wlan+P2P
}
