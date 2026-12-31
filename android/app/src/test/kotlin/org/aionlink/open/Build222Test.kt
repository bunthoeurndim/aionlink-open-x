package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
// 222 light-mode: 221 emulator pixel sample scaled CSS rects by
// bmp.width/innerWidth from origin (0,0); the screenshot is the full
// display while the WebView is inset by system bars, so the sample
// could land in the black nav strip (rail frac exactly 0.0, computed
// colours already light). Sample via WebView screen location + DPR.
class Build222Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version222(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 222"))
    assertTrue(read("build.gradle.kts").contains("0.42.0.222-research"))
  }
  @Test fun lightPixelSampleUsesWebViewOriginAndDpr(){
    val t=read("src/androidTest/java/org/aionlink/open/EmulatorScreenshotTest.kt")
    assertTrue(t.contains("fun lightMode222()"))
    assertTrue(t.contains("getLocationInWindow(webLoc)")) // PixelCopy window coords
    assertTrue(t.contains("PixelCopy.request"))
    assertTrue(t.contains("devicePixelRatio"))
    assertFalse(t.contains("bmp.width / vw"))
    assertFalse(t.contains("bmp.height / vh"))
  }
  @Test fun repaintTransformCannotStick(){
    val d=read("src/main/assets/carhome/dashboard.html")
    assertTrue(d.contains("setTimeout(clearT,120)"))
  }
  @Test fun audioPrivilegedOffAttemptPlan(){
    assertTrue(audioAttemptPlan(true).all { !it.privileged })
    assertEquals(3, audioAttemptPlan(true).size)
    assertFalse(privilegedFormatLegal(48000,2,2))
    assertTrue(privilegedFormatLegal(16000,1,2))
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertFalse(svc.contains("allowPrivilegedPlaybackCapture"))
    assertTrue(svc.contains("privCapture=off"))
    assertTrue(svc.contains("voiceCommunicationCaptureAllowed"))
    assertTrue(svc.contains("attemptThrew"))
  }
  @Test fun wheelLogging222(){
    val proj=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
    assertTrue(proj.contains("histogram"))
    assertTrue(proj.contains("DECRYPT-FAILED"))
  }
}
