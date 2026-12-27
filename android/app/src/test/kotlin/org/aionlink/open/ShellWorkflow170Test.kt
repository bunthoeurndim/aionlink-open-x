package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellWorkflow170Test {
 @Test fun matrix() {
  for (wifi in listOf(true,false))
    assertEquals(ShellService.WorkflowPath.SHELL_ON, ShellService.workflowPath(true,wifi))
  assertEquals(ShellService.WorkflowPath.WIFI_START, ShellService.workflowPath(false,true))
  assertEquals(ShellService.WorkflowPath.ROAD_DEGRADED, ShellService.workflowPath(false,false))
 }
}
