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
 @Test fun noPinBeforeShell191() {
  //191: 178 order restored, pin-before removed (broke binder catch)
  val src=java.io.File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertFalse(src.contains("pinTcpipBeforeShell"))
 }
}
