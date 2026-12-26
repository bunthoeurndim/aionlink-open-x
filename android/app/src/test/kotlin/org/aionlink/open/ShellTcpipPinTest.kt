package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** Build 169: tcpip pin port/boot guards. */
class ShellTcpipPinTest {
    @Test fun portRange() {
        assertTrue(ShellService.pinPortValid(20000)); assertTrue(ShellService.pinPortValid(45000))
        assertFalse(ShellService.pinPortValid(5555)); assertFalse(ShellService.pinPortValid(45001))
    }
    @Test fun pinOnlySameBoot() {
        assertTrue(ShellService.pinUsable(30000, 7, 7))
        assertFalse(ShellService.pinUsable(30000, 7, 8))
        assertFalse(ShellService.pinUsable(0, 7, 7))
    }
}
