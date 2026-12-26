package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellBinder175Test {
 @Test fun freshKillsStaleFirst(){ val c=ShellService.freshShellCommand("/data/app/base.apk","org.aionlink.open")
  assertTrue(c.startsWith("pkill -f '[S]hellServiceMain'")); assertTrue(c.contains("app_process")) }
 @Test fun stalePinNotUsable(){ assertFalse(ShellService.pinUsable(32559,1,2)); assertTrue(ShellService.pinUsable(32559,2,2)) }
}
