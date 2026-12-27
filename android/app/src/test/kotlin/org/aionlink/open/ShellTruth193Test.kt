package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellTruth193Test {
 @Test fun oneTruth193() {
  val main=java.io.File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  val audio=java.io.File("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").readText()
  val prev=java.io.File("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt").readText()
  assertFalse(main.contains("ShellService.service != null"))
  assertFalse(audio.contains("ShellService.service != null"))
  assertTrue(prev.contains("preview shell arrived (poll)"))
  assertTrue(prev.contains("ShellService.isRunning()"))
 }
}
