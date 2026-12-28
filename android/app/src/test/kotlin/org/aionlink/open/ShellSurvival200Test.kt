package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellSurvival200Test {
 @Test fun variants() {
  val dir="/data/app/base.apk"; val pkg="org.aionlink.open.lab"
  assertEquals(listOf("plain","setsid-sleep","nohup-sleep","setsid-protect"), ShellService.survivalVariants)
  assertTrue(ShellService.survivalCommand("plain",dir,pkg).contains("echo plain:"))
  val s=ShellService.survivalCommand("setsid-sleep",dir,pkg)
  assertTrue(s.contains("setsid app_process")); assertTrue(s.contains("sleep 2")); assertFalse(s.contains("setsid sh -c"))
  assertTrue(ShellService.survivalCommand("nohup-sleep",dir,pkg).contains("nohup app_process"))
  val p=ShellService.survivalCommand("setsid-protect",dir,pkg)
  assertTrue(p.contains(" protect ")); assertTrue(p.contains("sleep 2"))
 }
 @Test fun noAutoWirelessOff() {
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertFalse(svc.contains("wireless debugging turned OFF (ABA-safe)"))
  assertTrue(svc.contains("wireless kept ON (200"))
  assertTrue(svc.contains("Shell survival ["))
  assertTrue(svc.contains("protectSelf"))
  val bank=File("src/main/kotlin/org/aionlink/open/BankMode.kt").readText()
  assertTrue(bank.contains("onCarDisconnected"))
  assertFalse(bank.contains("return if (canWrite(context)) set(context, true) else false"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Shell survival test (wireless OFF variants)"))
  assertTrue(main.contains("Bank mode ON")) // 203 text supersedes 200
  assertFalse(main.contains("shell keeps running, bank apps can open"))
 }
 @Test fun persisted201() {
  assertEquals("Shell survival results (202): plain=FAIL(died) setsid-sleep=PASS",
   ShellService.survivalSummary(listOf("plain=FAIL(died)","setsid-sleep=PASS")))
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("saveSurvival(context, survivalSummary(results)"))
  assertTrue(svc.contains(".commit()"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("survivalPersisted(getApplication())"))
  assertTrue(main.contains("survivalPersisted(context)"))
 }
 @Test fun upload202() {
  assertTrue(ReportUploader.uploadStatus202("uploading").contains("Uploading diagnostics"))
  assertTrue(ReportUploader.uploadStatus202("ok","t").contains("uploaded"))
  assertTrue(ReportUploader.uploadStatus202("queued").contains("queued"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Upload diagnostics")); assertTrue(main.contains("uploadDiagnostics"))
  val spike=File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertTrue(spike.contains("execSync TIMEOUT")); assertTrue(spike.contains("timeoutMs"))
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("running="))
 }
}
