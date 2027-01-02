package org.aionlink.open
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
class Media208Test {
  private fun read(vararg paths: String): String =
    paths.map(::File).first { it.exists() }.readText()
  private fun dash() = read(
    "src/main/assets/carhome/dashboard.html",
    "app/src/main/assets/carhome/dashboard.html",
    "android/app/src/main/assets/carhome/dashboard.html")
  private fun kt(name: String) = read(
    "src/main/kotlin/org/aionlink/open/$name",
    "app/src/main/kotlin/org/aionlink/open/$name",
    "android/app/src/main/kotlin/org/aionlink/open/$name")

  @Test fun prototypeMediaStyle208() {
    val s = dash()
    // Sharp thumbnail + same art blurred/saturated behind + scrim
    assertTrue(s.contains("id=\"pillBgA\"") && s.contains("id=\"pillBgB\""))
    assertTrue(s.contains("id=\"msBgA\"") && s.contains("id=\"msBgB\""))
    assertTrue(s.contains("blur(48px) saturate(1.6)"))
    assertTrue(s.contains("aaApplyArtBg('pill', pillArtSrc)"))
    assertTrue(s.contains("aaApplyArtBg('ms', ba.src"))
    assertTrue(s.contains("transition:opacity .65s")) // crossfade
    // Thumbnail edge/shadow/highlight, text hierarchy
    assertTrue(s.contains("border:1px solid rgba(255,255,255,.25)"))
    assertTrue(s.contains("inset 0 1px 0 rgba(255,255,255,.35)"))
    assertTrue(s.contains("color:rgba(255,255,255,.82)"))
    assertTrue(s.contains("color:rgba(255,255,255,.68)"))
    // Symmetric two rows, equal pills, labels
    assertTrue(s.contains("body.aa-theme #pillPrev{order:1}"))
    assertTrue(s.contains("body.aa-theme #pillShuffle{order:4}"))
    assertTrue(s.contains("grid-template-columns:repeat(3,1fr)"))
    assertTrue(s.contains("<span class=\"ctl-label\">Shuffle</span>"))
    assertTrue(s.contains("<span class=\"ctl-label\">Like</span>"))
    assertTrue(s.contains("<span class=\"ctl-label\">Repeat</span>"))
    assertTrue(s.contains("id=\"msLike\""))
    // Full map / Split, OSM HTML + Google native pill
    assertTrue(s.contains("id=\"aaFullMapBtn\""))
    assertTrue(s.contains("aa-full-map"))
    assertTrue(s.contains("__aaToggleFullMap"))
    assertTrue(s.contains("__aaSplitMap"))
    assertTrue(s.contains("reportAaMapButton"))
    val bridge = kt("DashboardBridge.kt")
    assertTrue(bridge.contains("fun reportAaMapButton"))
    assertTrue(bridge.contains("aaFullMap = mode == \"full\""))
    assertTrue(kt("AppsPreviewActivity.kt").contains("aaMapButton"))
    assertTrue(kt("CarModeDisplay.kt").contains("aaMapButton"))
    // Version bump both
    val gradle = read("build.gradle.kts", "app/build.gradle.kts", "android/app/build.gradle.kts")
    assertTrue(gradle.contains("versionCode = 242"))
    assertTrue(gradle.contains("0.42.0.242-research"))
  }
}
