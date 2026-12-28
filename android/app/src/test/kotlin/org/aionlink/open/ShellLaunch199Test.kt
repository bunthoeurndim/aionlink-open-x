package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellLaunch199Test {
 @Test fun plainPrimaryNoSetsid(){
  val c=ShellService.freshShellCommand("/data/app/base.apk","org.aionlink.open.lab")
  assertFalse(c.contains("setsid")); assertFalse(c.contains("nohup")); assertFalse(c.contains("pkill"))
  assertTrue(c.contains("echo plain:"))
 }
 @Test fun freshLogAndFallbackAndDump(){
  assertTrue(ShellService.launchLogResetCommand().contains("> /data/local/tmp/aionlink-shell.log"))
  val f=ShellService.fallbackShellCommand("/data/app/base.apk","org.aionlink.open.lab")
  assertTrue(f.contains("echo fallback:")); assertFalse(f.contains("setsid"))
  assertTrue(ShellService.dumpCommand().contains("app_process"))
 }
 @Test fun sourceGuards(){
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("takeLast(3000)"))
  assertTrue(svc.contains("Shell launch proof: fresh start line"))
  assertTrue(svc.contains("launch proof pending hold-stream")) // 209: no fallback without pid-dead evidence
  assertTrue(svc.contains("no fallback without evidence"))
  assertFalse(svc.contains("dump?.take(3000)"))
 }
}
