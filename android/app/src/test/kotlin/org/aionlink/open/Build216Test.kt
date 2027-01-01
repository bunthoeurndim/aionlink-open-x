package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build216Test {
  @Test fun dedupeSameDownWithinWindow() {
    WheelKeyDedupe.reset()
    assertTrue(WheelKeyDedupe.accept(0, 87, 1000))
    assertFalse(WheelKeyDedupe.accept(0, 87, 1100)) // CONTROL+UIBC same press
    assertTrue(WheelKeyDedupe.accept(1, 87, 1150))  // UP always passes
    assertTrue(WheelKeyDedupe.accept(0, 87, 1400))  // genuine rapid press
    assertTrue(WheelKeyDedupe.accept(0, 88, 1450))  // different key
  }
  @Test fun wiringPresent() {
    val s = File("src/main/kotlin/org/aionlink/open/ProjectionSession.kt").readText()
    assertTrue(s.contains("handleWheelKey")); assertTrue(s.contains("CONTROL12"))
    assertTrue(s.contains("wheel-key UIBC type2"))
    val gradle = File("build.gradle.kts").readText()
    assertTrue(gradle.contains("versionCode = 236"))
  }
}
