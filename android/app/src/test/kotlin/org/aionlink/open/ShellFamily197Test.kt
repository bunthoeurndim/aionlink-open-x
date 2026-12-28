package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellFamily197Test {
 @Test fun detachedSetsidWithPlainFallbackLogged(){
  val c=ShellService.detachedShellCommand("/data/app/base.apk","org.aionlink.open.lab")
  assertTrue(c.contains("command -v setsid"))
  assertTrue(c.contains("setsid sh -c"))
  assertTrue(c.contains("echo setsid:"))
  assertTrue(c.contains("echo plain:"))
  assertTrue(c.contains(">>/data/local/tmp/aionlink-shell.log 2>&1"))
  assertFalse(c.contains("pkill"))
  assertEquals(-1, c.indexOf("ShellServiceMain"))
 }
 @Test fun autoRestartBackoffAndCap(){
  assertEquals(5000L, ShellService.autoRestartDelayMs(1))
  assertEquals(15000L, ShellService.autoRestartDelayMs(2))
  assertEquals(30000L, ShellService.autoRestartDelayMs(3))
  assertTrue(ShellService.shouldAutoRestart(0))
  assertTrue(ShellService.shouldAutoRestart(2))
  assertFalse(ShellService.shouldAutoRestart(3))
 }
 @Test fun sourceGuards(){
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("duplicate ignored"))
  assertTrue(svc.contains("stale binder died, healthy binder kept"))
  assertTrue(svc.contains("receiver kept registered (permanent"))
  assertTrue(svc.contains("no ADB probe after wireless off"))
  assertTrue(svc.contains("one launch only")) // 209 hold-stream replaces 197 exec guard
  assertFalse(svc.contains("unregisterReceiver(it)"))
  val spike=File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertTrue(spike.contains("Shell ADB reset skipped: shell running, protected (205)"))
  val bank=File("src/main/kotlin/org/aionlink/open/BankMode.kt").readText()
  assertTrue(bank.contains("putIfChanged"))
 }
}
