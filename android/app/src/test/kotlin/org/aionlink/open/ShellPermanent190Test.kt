package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellPermanent190Test {
 @Test fun pairOnceNoSpam() {
  assertFalse(ShellPairing.shouldStartPairing(true,false,100000,0))
  assertTrue(ShellPairing.shouldStartPairing(false,false,100000,0))
  assertTrue(ShellPairing.shouldStartPairing(true,true,100000,0))
  assertFalse(ShellPairing.shouldStartPairing(false,false,30000,0))
 }
 @Test fun pinBeforeShellOnly() {
  assertTrue(ShellService.shouldPinBeforeShell(false,0,true))
  assertFalse(ShellService.shouldPinBeforeShell(true,0,true))
  assertFalse(ShellService.shouldPinBeforeShell(false,12345,true))
  assertFalse(ShellService.shouldPinBeforeShell(false,0,false))
 }
}
