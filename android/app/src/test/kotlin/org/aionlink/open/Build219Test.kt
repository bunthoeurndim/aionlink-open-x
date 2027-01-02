package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build219Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  private fun kt(name:String)=read("src/main/kotlin/org/aionlink/open/$name")
  @Test fun miniSurfaceAboveWebViewBelowPills(){
    val mini=kt("MiniApp.kt")
    assertTrue(mini.contains("setZOrderMediaOverlay(true)"))
    assertTrue(mini.contains("elevation = 4f"))
    // 221: no bringToFront fight over live surface (see Build221Test)
    assertTrue(mini.contains("host ready raised"))
    // Pills stay above the mini surface in both hosts.
    assertTrue(kt("AppsPreviewActivity.kt").contains("elevation = 12f"))
    assertTrue(kt("CarModeDisplay.kt").contains("elevation = 12f"))
    // Audit logs z-order evidence for the next diagnostics.
    assertTrue(mini.contains("zIndex=")); assertTrue(mini.contains("surfGen="))
    assertTrue(mini.contains("boundGen=")); assertTrue(mini.contains("mediaOverlay=true"))
  }
  @Test fun rebindOncePerSurfaceGeneration(){
    val mini=kt("MiniApp.kt")
    assertTrue(mini.contains("surfaceGen++"))
    assertTrue(mini.contains("boundGen != surfaceGen"))
    assertTrue(mini.contains("open same-surface, no rebind"))
    assertTrue(mini.contains("surface changed"))
    // 1-2px fit jitter must not recreate the host display.
    assertTrue(mini.contains("kotlin.math.abs(w - hostW) > 2"))
    // 218 restore + 215 gating kept.
    assertTrue(mini.contains("visibility = VISIBLE")); assertTrue(mini.contains("isClickable = isReady"))
    val gradle=read("build.gradle.kts")
    assertTrue(gradle.contains("versionCode = 242"))
    assertTrue(gradle.contains("0.42.0.242-research"))
  }
}
