package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellLaunch195Test {
 @Test fun plainLaunchFirstNoWrapper(){
  val c=ShellService.plainShellCommand("/data/app/base.apk","org.aionlink.open.lab")
  assertFalse(c.contains("nohup")); assertFalse(c.contains("setsid"))
  assertTrue(c.contains("CLASSPATH=/data/app/base.apk app_process /system/bin"))
  assertTrue(c.contains(">>/data/local/tmp/aionlink-shell.log 2>&1"))
  assertTrue(c.contains("echo plain:"))
  assertFalse(c.contains(">/dev/null 2>&1"))
 }
 @Test fun freshKillCannotMatchOwnCmdline(){
  val c=ShellService.freshShellCommand("/data/app/base.apk","org.aionlink.open.lab")
  assertTrue(c.startsWith("pkill -f '[S]hellServiceMain'"))
  // No literal target after the bracket pattern: class built from parts.
  assertEquals(-1, c.indexOf("ShellServiceMain", 30))
  assertTrue(c.contains("app_process"))
 }
 @Test fun retryUsesPlainToo(){
  assertEquals(ShellService.plainShellCommand("/a.apk","p"),
               ShellService.detachedShellCommand("/a.apk","p"))
 }
}
