package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellBinder175Test {
 @Test fun freshKillsStaleFirst(){ val c=ShellService.freshShellCommand("/data/app/base.apk","org.aionlink.open")
  assertTrue(c.startsWith("pkill -f '[S]hellServiceMain'")); assertTrue(c.contains("app_process")) }
}
