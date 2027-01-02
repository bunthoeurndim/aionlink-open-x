package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
// 224 screen-off mini touch: partial wake lock held CPU only; the
// mini display's own power group slept, and 213 requestDisplayPower
// fill-by-type could pass boolean false (OFF) / STATE_ON (invalid).
class Build224Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version224(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 244"))
    assertTrue(read("build.gradle.kts").contains("0.42.0.244-research"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 244"))
  }
  @Test fun preflightDecision(){
    assertTrue(screenOffPreflight224(false, 1, 0))       // panel off, virtual not ON
    assertTrue(screenOffPreflight224(false, 2, 21_000))  // focus may be lost
    assertTrue(screenOffPreflight224(false, 2, 3_000)) // 233 refocus after 2s
    assertFalse(screenOffPreflight224(false, 2, 1_000))  // recently recovered
    assertFalse(screenOffPreflight224(true, 1, 99_000))  // panel on: never
  }
  @Test fun displayGroupWakeAndExactPower(){
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertFalse(svc.contains("acquireDisplayWakeLock(")) // 233 old bright lock kept panel on; 241 dim lock is acquireDisplayWakeLock241(
    assertFalse(svc.contains("SCREEN_BRIGHT")) // 233/241 no bright lock
    assertFalse(svc.contains("acquireDisplayWakeLock241(")) // 243 dim lock removed: woke/kept panel on (__32)
    assertFalse(svc.contains("SCREEN_DIM_WAKE_LOCK")) // 243 no dim lock
    assertTrue(svc.contains("wakeMiniGroup"))
    assertTrue(svc.contains("refocusStillOn"))
    assertTrue(svc.contains("requestDisplayPower(int,boolean=true)"))
    assertTrue(svc.contains("requestDisplayPower(int,STATE_UNKNOWN)"))
    assertTrue(svc.contains("userActivityMini"))
    assertTrue(svc.contains("preflight224"))
    assertFalse(svc.contains("STATE_ON; ints++")) // old fill-by-type
    assertFalse(svc.contains("KEYCODE_WAKEUP,"))
    // No DEVICE_DISPLAY_GROUP: it ties mini to panel sleep.
    assertFalse(svc.contains("32768 /* DEVICE_DISPLAY_GROUP */ or"))
    assertTrue(svc.contains("131072")) // 233 desktop content-switch, steal-focus removed
  }
  @Test fun latchAndPreviewKeepAlive(){
    val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
    assertTrue(car.contains("latchedMiniView"))
    val prev=read("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt")
    assertTrue(prev.contains("keepAlive = false"))
  }
  @Test fun mediaStopOnDisconnect224(){
    val ms=read("src/main/kotlin/org/aionlink/open/MediaStop224.kt")
    assertTrue(ms.contains("getActiveSessions"))
    assertTrue(ms.contains("transportControls.pause()"))
    assertTrue(ms.contains("KEYCODE_MEDIA_PAUSE"))
    assertFalse(ms.contains("KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE")) // code form; doc comment names the toggle it avoids
    assertTrue(ms.contains("YouTubeSession.pause()"))
    assertTrue(ms.contains("LocalMusicPlayer.pause()"))
    val ps=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
    assertTrue(ps.contains("if (reason != null && hadSession) MediaStop224.pauseAllOnDisconnect"))
    assertTrue(ps.indexOf("pauseAllOnDisconnect") < ps.indexOf("stopStream(reason ?:"))
    assertTrue(ps.contains("MediaStop224.cancelPending()"))
  }
}
