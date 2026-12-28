package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellLaunch196Test {
 @Test fun dumpShowsProcessAndLog(){
  val c=ShellService.dumpCommand()
  assertTrue(c.contains("ps -A")); assertTrue(c.contains("tail -40"))
  assertTrue(c.contains(ShellService.SHELL_LOG))
 }
}
