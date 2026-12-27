package org.aionlink.open
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
class AndroidAutoThemeTest {
  private fun dash(): String {
    val c = listOf(
      "src/main/assets/carhome/dashboard.html",
      "app/src/main/assets/carhome/dashboard.html",
      "android/app/src/main/assets/carhome/dashboard.html")
    return c.map(::File).first { it.exists() }.readText()
  }
  @Test fun nightMapDefaultAndAutoOptIn() {
    val s = dash()
    assertTrue(s.contains("data-home-theme=\"nightmap\""))
    assertTrue(s.contains("data-home-theme=\"auto\""))
    assertTrue(s.contains("homeTheme||'nightmap'"))
    assertTrue(s.contains("body.aa-theme #mediaPill"))
    assertTrue(s.contains("aa-focus-media"))
    assertTrue(s.contains("aa-focus-map"))
    assertTrue(s.contains("$('mapFixed').addEventListener('click'"))
  }
  // Build 180 regression: missing listener target crashed dashboard JS,
  // killing Settings/theme wiring. Build 185: notification Open button
  // removed on purpose — no #nbOpen element and no dead listener.
  @Test fun everyListenerTargetExists() {
    val s = dash()
    val ids = Regex("id=\"([^\"]+)\"").findAll(s).map { it.groupValues[1] }.toSet()
    val missing = Regex("\\$\\('([A-Za-z0-9_-]+)'\\)\\.addEventListener")
      .findAll(s).map { it.groupValues[1] }.filter { it !in ids }.toList()
    assertEquals(emptyList<String>(), missing)
    assertTrue(!s.contains("id=\"nbOpen\""))
    assertTrue(!s.contains("$('nbOpen')"))
  }
}
