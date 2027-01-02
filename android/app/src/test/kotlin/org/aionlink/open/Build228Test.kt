package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build228Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version228(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 241"))
    assertTrue(read("build.gradle.kts").contains("0.42.0.241-research"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 241"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/PerfMonitor.kt").contains("Performance monitor (241)"))
  }
  @Test fun appleStyle228(){
    val at=read("src/main/kotlin/org/aionlink/open/AssistiveTouch227.kt")
    // Apple menu: dark translucent rounded square, icon over small label, no cell boxes
    listOf("0xD92C2C2E","cornerRadius = dp(32)","AssistiveIcon228",
      "textSize = 12f","state_pressed","Color.TRANSPARENT",
      "menuW = dp(232)","menuH = dp(232)")
      .forEach{assertTrue(it,at.contains(it))}
    // concentric-ring button colours
    listOf("0x8C2C2C2E","0x8C8E8E93","0xB3AEAEB2","0xF2FFFFFF")
      .forEach{assertTrue(it,at.contains(it))}
    // canvas icons for all four actions, no glyph text icons
    listOf("AssistiveIcon228.BACK","AssistiveIcon228.HOME",
      "AssistiveIcon228.KEYBOARD","AssistiveIcon228.CLOSE","onDraw")
      .forEach{assertTrue(it,at.contains(it))}
    assertFalse(at.contains("textSize = 17f"))
    assertFalse(at.contains("0x33FFFFFF)\n                    }\n                    layoutParams = LinearLayout.LayoutParams(0, dp(68)"))
  }
}
