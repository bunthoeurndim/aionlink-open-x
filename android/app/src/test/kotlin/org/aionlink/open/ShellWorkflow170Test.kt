package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellWorkflow170Test {
 @Test fun matrix() {
  // shell on wins every wifi/wireless/bank/entry state
  for (wifi in listOf(true,false)) for (pinned in listOf(true,false))
    assertEquals(ShellService.WorkflowPath.SHELL_ON, ShellService.workflowPath(true,wifi,pinned))
  assertEquals(ShellService.WorkflowPath.LOOPBACK_RESTART, ShellService.workflowPath(false,false,true))
  assertEquals(ShellService.WorkflowPath.LOOPBACK_RESTART, ShellService.workflowPath(false,true,true))
  assertEquals(ShellService.WorkflowPath.WIFI_START, ShellService.workflowPath(false,true,false))
  assertEquals(ShellService.WorkflowPath.ROAD_DEGRADED, ShellService.workflowPath(false,false,false))
 }
 @Test fun detached() {
  val c=ShellService.detachedShellCommand("/data/app/base.apk","org.aionlink.open")
  assertTrue(c.startsWith("nohup")); assertTrue(c.contains("&")); assertTrue(c.contains("ShellServiceMain"))
 }
 @Test fun failureDetail() {
  val d=ShellSpike.failureDetail(java.io.IOException(null, IllegalStateException("cause-x")))
  assertTrue(d.contains("IOException")); assertTrue(d.contains("cause-x"))
 }
}
