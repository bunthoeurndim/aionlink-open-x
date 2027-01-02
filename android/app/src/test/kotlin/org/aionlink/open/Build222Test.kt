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
    assertTrue(read("build.gradle.kts").contains("versionCode = 243"))
    assertTrue(read("build.gradle.kts").contains("0.42.0.243-research"))
  }
  @Test fun lightPixelSampleUsesWebViewOriginAndDpr(){
    val t=read("src/androidTest/java/org/aionlink/open/EmulatorScreenshotTest.kt")
    assertTrue(t.contains("fun lightMode222()"))
    assertTrue(t.contains("getLocationInWindow(webLoc)")) // PixelCopy window coords
    assertTrue(t.contains("PixelCopy.request"))
    assertTrue(t.contains("devicePixelRatio"))
    // fix3 deterministic light: apply once, wait painted+computed,
    // scale from actual WebView px/CSS px, PixelCopy WebView rect.
    assertTrue(t.contains("__lightPainted"))
    assertTrue(t.contains("val scaleX = webW / vw"))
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
    // histogram/DECRYPT-FAILED live in transport-wifi
    // SessionControlServer, not ProjectionSession (fix3:42).
    val ctl=listOf("../transport-wifi/src/main/kotlin/org/aionlink/wifi/SessionControlServer.kt",
      "android/transport-wifi/src/main/kotlin/org/aionlink/wifi/SessionControlServer.kt",
      "transport-wifi/src/main/kotlin/org/aionlink/wifi/SessionControlServer.kt")
      .map(::File).first{it.exists()}.readText()
    assertTrue(ctl.contains("histogram"))
    assertTrue(ctl.contains("wheel-key CONTROL12 DECRYPT-FAILED"))
  }
}
