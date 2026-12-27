package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellLaunch189Test {
 @Test fun detachedLogsNotDevNull() {
  val c = ShellService.detachedShellCommand("/data/app/base.apk", "org.aionlink.open")
  assertTrue(c.contains(ShellService.SHELL_LOG))
  assertFalse(c.contains(">/dev/null 2>&1"))
  assertTrue(c.contains("ShellServiceMain org.aionlink.open"))
 }
 @Test fun plainFallbackNoNohupSetsid() {
  val c = ShellService.plainShellCommand("/data/app/base.apk", "org.aionlink.open")
  assertFalse(c.contains("nohup")); assertFalse(c.contains("setsid"))
  assertTrue(c.startsWith("CLASSPATH=/data/app/base.apk app_process"))
  assertTrue(c.contains(ShellService.SHELL_LOG))
 }
}
