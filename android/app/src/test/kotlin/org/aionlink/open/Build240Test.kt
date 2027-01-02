package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build240Test {
 private fun read(p:String)=File(p).readText()
 @Test fun dexPrefsSystemContext240(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 242"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.242-research"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 242"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // __29: shell service context is system context (package android,
  // no data dir) -- SharedPreferences there throws on every create.
  assertFalse(svc.contains("getSharedPreferences"))
  assertFalse(svc.contains("dexPrefs237"))
  assertTrue(svc.contains("/data/local/tmp/aionlink-dex-saved240.txt"))
  assertTrue(svc.contains("dexSavedLoad240"))
  assertTrue(svc.contains("dexSavedStore240"))
  // cleanup can never throw into create/release again
  assertTrue(svc.contains("try { restoreDex240() } catch (t: Throwable)"))
  assertTrue(svc.contains("dex240 restore failed"))
  // 237 forced-off + Samsung gate kept
  assertTrue(svc.contains("settings delete system dex_on_external_display"))
  assertTrue(svc.contains("dexSettingsAllowed238"))
  // handshake: only 240 proceeds; 239 shell restarts
  assertTrue(svc.contains("\"241 pid="))
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  assertTrue(mini.contains("info.startsWith(\"241 \")"))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("239 pid=1 stage=throwable", true))
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("241 pid=1 stage=none", true))
  // stage preserved on throw
  assertTrue(svc.contains("prev=\$createStage239"))
 }
}
