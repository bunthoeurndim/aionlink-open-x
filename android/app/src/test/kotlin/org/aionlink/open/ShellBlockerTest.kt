package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Test

/** Build 157: exact shell blocker from evidence. */
class ShellBlockerTest {
    private fun b(dev: Boolean = true, wifi: Boolean = true, key: Boolean = true,
                  auth: Boolean = false, adb: Boolean? = null, binder: Boolean = false) =
        ShellService.classifyBlocker(dev, wifi, key, auth, adb, binder)

    @Test fun ready() = assertEquals(ShellService.Blocker.READY, b(binder = true))
    @Test fun devOff() = assertEquals(ShellService.Blocker.DEV_OPTIONS_OFF, b(dev = false))
    @Test fun wirelessOff() = assertEquals(ShellService.Blocker.WIRELESS_OFF, b(wifi = false))
    @Test fun noKeyUnpaired() = assertEquals(ShellService.Blocker.UNPAIRED, b(key = false))
    @Test fun authRejectedUnpaired() = assertEquals(ShellService.Blocker.UNPAIRED, b(auth = true, adb = false))
    @Test fun portNotFound() = assertEquals(ShellService.Blocker.PORT_NOT_FOUND, b(adb = false))
    @Test fun binderTimeout() = assertEquals(ShellService.Blocker.BINDER_TIMEOUT, b(adb = true))
    @Test fun starting() = assertEquals(ShellService.Blocker.STARTING, b())
    @Test fun manualHotspotApNotConnectedWifi() =
        assertEquals(ShellService.WifiState.HOTSPOT_ACTIVE, ShellService.classifyWifi(false, false, false, true))
}
