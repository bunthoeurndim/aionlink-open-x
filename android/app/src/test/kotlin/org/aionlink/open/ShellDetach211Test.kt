package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellDetach211Test {
 @Test fun detach211() {
  val root = listOf(File("src/main"), File("android/app/src/main"), File("../android/app/src/main")).first { it.exists() }
  val shell = File(root, "kotlin/org/aionlink/open/ShellService.kt").readText()
  val perf = File(root, "kotlin/org/aionlink/open/PerfMonitor.kt").readText()
  val aidl = File(root, "aidl/org/aionlink/open/IShizukuAudioService.aidl").readText()
  assertTrue(shell.contains("starter212")); assertTrue(shell.contains("libaionlink_shell_starter.so"))
  assertTrue(shell.contains("starter-stream-closed")); assertFalse(shell.contains("daemonize211()"))
  assertTrue(shell.contains("survivalVariants = listOf(\"starter212\""))
  assertTrue(shell.contains("svc wifi disable")); assertTrue(shell.contains("already running, protected"))
  assertTrue(aidl.contains("execShell")); assertTrue(perf.contains("GREEN only shell alive"))
 }
}
