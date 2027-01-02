package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build242Test {
 private fun read(p:String)=File(p).readText()
 @Test fun wheelDispatch242(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 243"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.243-research"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 243"))
  val proj=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
  // __31: no wheel frame arrived in DeX (keys=0, no method 12);
  // 229 handle/dedupe path kept, dispatch strengthened + logged
  assertTrue(proj.contains("handleWheelKey(key.action, key.keyCode, key.metaState, \"CONTROL12\")"))
  assertTrue(proj.contains("WheelKeyDedupe.accept"))
  assertTrue(proj.contains("wheel242 listening CONTROL12+UIBC"))
  assertTrue(proj.contains("dispatchMediaButtonEvent(event242)"))
  assertTrue(proj.contains("wheel242 session pkg="))
  assertTrue(proj.contains("wheel242 dex-display inject"))
  assertTrue(proj.contains("wheel242 audio-manager fallback"))
  // Standard route string + Lite bridge untouched
  assertTrue(proj.contains("route=mediaSession"))
  assertTrue(proj.contains("headunitBridge?.key(key.action, key.keyCode)"))
  val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
  assertTrue(car.contains("fun mediaKey242"))
  assertTrue(car.contains("if (!dexPure234 || miniAppDisplayId <= 0) return false"))
  // handshake requires 242 shell; 241 stale restarts
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("243 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("241 pid=1 stage=none", true))
  // 241 screen-off/audio fixes retained
  assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertFalse(svc.contains("acquireDisplayWakeLock241")) // 243 removed
  assertTrue(svc.contains("reassertDexDecors241"))
 }
}
