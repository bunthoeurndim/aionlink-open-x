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
 // 197 supersedes: fresh start has NO pkill (killed healthy shell),
 // launch is setsid-or-plain detached. See ShellFamily197Test.
 @Test fun freshStartNoPkill(){
  val c=ShellService.freshShellCommand("/data/app/base.apk","org.aionlink.open.lab")
  assertFalse(c.contains("pkill"))
  assertTrue(c.contains("app_process"))
 }
}
