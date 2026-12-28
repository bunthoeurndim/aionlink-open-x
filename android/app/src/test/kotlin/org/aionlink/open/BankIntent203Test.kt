package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class BankIntent203Test {
 @Test fun intentGuardsFamily() {
  val bank=File("src/main/kotlin/org/aionlink/open/BankMode.kt").readText()
  assertTrue(bank.contains("bank_intent"))
  assertTrue(bank.indexOf("if (on) setBankIntent(context, true)") < bank.indexOf("if (!set(context, on"))
  assertEquals(2, bank.split("if (bankIntent(context))").size - 1) // car connect+disconnect
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("bank intent ON (203), wireless stays OFF"))
  assertTrue(svc.contains("no auto-restart, wireless stays OFF until Resume"))
  assertTrue(svc.contains("fun resumeFromBank"))
  assertTrue(svc.contains("waitForWifi")) // 204 wifi wait supersedes fail-fast
  assertTrue(svc.contains("attempt(n + 1)"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("tap Resume (wireless ON + restart shell)"))
  assertTrue(main.contains("resumeFromBank"))
 }
}
