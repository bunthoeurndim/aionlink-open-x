package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellBinder175Test {
 // 197 supersedes 175: NO pkill on fresh start (killed healthy shell).
 @Test fun freshStartNoPkill(){ val c=ShellService.freshShellCommand("/data/app/base.apk","org.aionlink.open")
  assertFalse(c.contains("pkill")); assertTrue(c.contains("app_process")) }
}
