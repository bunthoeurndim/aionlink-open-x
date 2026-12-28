package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** Build 166: wireless ON only to start a dead shell. */
class BankModeTest {
    @Test fun bankOnNeverEnablesWireless() {
        assertFalse(BankMode.shouldEnableWireless(on = true, shellRunning = true))
        assertFalse(BankMode.shouldEnableWireless(on = true, shellRunning = false))
    }
    @Test fun bankOffRunningShellStaysAbaSafe() =
        assertTrue(BankMode.shouldEnableWireless(on = false, shellRunning = true)) // 200 keep wireless ON
    @Test fun bankOffDeadShellEnablesWireless() =
        assertTrue(BankMode.shouldEnableWireless(on = false, shellRunning = false))
}
