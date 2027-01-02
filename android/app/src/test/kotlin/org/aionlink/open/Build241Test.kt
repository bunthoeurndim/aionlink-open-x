package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build241Test {
 private fun read(p:String)=File(p).readText()
 @Test fun dexScreenOffTaskbarAudio241(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 242"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.242-research"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 242"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // __30: virtualState=4 panel off, inject dropped; hold mini group only
  assertTrue(svc.contains("acquireDisplayWakeLock241"))
  assertTrue(svc.contains("SCREEN_DIM_WAKE_LOCK"))
  assertTrue(svc.contains("displayWakeLockDisabled241 = true"))
  assertTrue(svc.contains("releaseDisplayWakeLock241() // 241"))
  assertFalse(svc.contains("PowerManager.ACQUIRE_CAUSES_WAKEUP"))
  assertFalse(svc.contains("KeyEvent.KEYCODE_WAKEUP"))
  // taskbar/decors re-assert, no DeX relaunch
  assertTrue(svc.contains("reassertDexDecors241"))
  assertTrue(svc.contains("Intent.ACTION_SCREEN_ON"))
  assertTrue(svc.contains("Intent.ACTION_USER_PRESENT"))
  assertTrue(svc.contains("keyguard241="))
  assertTrue(svc.contains("refocus=dex234-skip-relaunch(own-focus)"))
  // handshake + audio residual
  assertTrue(svc.contains("\"242 pid="))
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  assertTrue(mini.contains("info.startsWith(\"242 \")"))
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("242 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("241 pid=1 stage=none", true))
  assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
  // regression: Standard/non-Samsung/wheel/sound paths untouched in svc
  assertTrue(svc.contains("dexSettingsAllowed238"))
  assertTrue(svc.contains("presentation238=standard non-samsung"))
 }
}
