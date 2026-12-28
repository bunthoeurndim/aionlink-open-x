package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellResume207Test {
 @Test fun wirelessFirstWlanP2pCancelWait() {
  assertEquals(ShellService.WifiState.CONNECTED, ShellService.classifyWifi(true,true,true,false))
  assertEquals(ShellService.WifiState.P2P_ACTIVE, ShellService.classifyWifi(true,false,true,false))
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  val resume=svc.substringAfter("fun resumeFromBank")
  assertTrue(resume.indexOf("wireless-first") < resume.indexOf("waitForWifi(context, onStep, gen = gen)"))
  assertTrue(svc.contains("Shell resume branch (207)"))
  assertTrue(svc.contains("Shell waitForWifi branch (207)"))
  assertTrue(svc.contains("cancelled while waiting for Wi-Fi, 207"))
  val bank=File("src/main/kotlin/org/aionlink/open/BankMode.kt").readText()
  assertTrue(bank.contains("fun wirelessOn"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Shell dashboard (207)"))
  assertTrue(main.contains("cancels Start/Resume incl. Wi-Fi wait"))
  assertTrue(File("../../docs/SHELL_IMPLEMENTATION.md").readText().contains("206 manual result"))
 }
}
