package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build227Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version227(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 245"))
    assertTrue(read("build.gradle.kts").contains("0.42.0.245-research"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 245"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/PerfMonitor.kt").contains("Performance monitor (245)"))
  }
  @Test fun snap227(){
    // 1280x640dp car stage in px terms: pw=1920 ph=960 size=96 margin=15
    assertEquals(15f to 400f, AssistiveSnap227.snap(200f,400f,1920,960,96,15)) // left
    assertEquals(1809f to 400f, AssistiveSnap227.snap(1600f,400f,1920,960,96,15)) // right
    assertEquals(900f to 15f, AssistiveSnap227.snap(900f,120f,1920,960,96,15)) // top
    assertEquals(900f to 849f, AssistiveSnap227.snap(900f,760f,1920,960,96,15)) // bottom
    // out-of-bounds drop clamps, then snaps to that edge
    assertEquals(15f to 849f, AssistiveSnap227.snap(-500f,5000f,1920,960,96,15))
  }
  @Test fun menuPos227(){
    // button at right edge: menu opens to its left, clamped inside
    val (mx,my)=AssistiveSnap227.menuPos(1809f,400f,1920,960,96,330,252,18,12)
    assertTrue(mx+330<=1920-12); assertTrue(my>=12 && my+252<=960-12)
    // button at left/top corner: menu to the right, clamped at margin
    val (lx,ly)=AssistiveSnap227.menuPos(15f,15f,1920,960,96,330,252,18,12)
    assertTrue(lx>15f); assertEquals(12f,ly)
  }
  @Test fun assistiveSource227(){
    val at=read("src/main/kotlin/org/aionlink/open/AssistiveTouch227.kt")
    listOf("\"Back\"","\"Home\"","\"Keyboard\"","\"Close\"",
      "IDLE_ALPHA = 0.4f","IDLE_MS = 3000L","snapToEdge",
      "getSharedPreferences(\"assistive227\"","contains227",
      "dispatchTouchEvent","onWindowBounds227","windowMode")
      .forEach{assertTrue(it,at.contains(it))}
    val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
    assertTrue(car.contains("assistiveContains227"))
    assertTrue(car.contains("windowMode = true"))
    assertTrue(car.contains("FLAG_NOT_TOUCH_MODAL"))
    assertTrue(car.contains("FLAG_NOT_FOCUSABLE"))
    assertFalse(car.contains("MiniToolbar226"))
    val prev=read("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt")
    assertTrue(prev.contains("assistive227?.show227()"))
    assertTrue(prev.contains("toolbarKeyboard()"))
    assertTrue(prev.contains("prepareKeyboard(miniAppDisplayId)"))
    assertFalse(prev.contains("MiniToolbar226"))
  }
}
