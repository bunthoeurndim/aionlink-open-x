package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build238Test {
 private fun read(p:String)=File(p).readText()
 @Test fun nonSamsungDexGuard238(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 240"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 240"))
  assertFalse(SamsungDex233.dexSettingsAllowed238("Google","google"))
  assertFalse(SamsungDex233.dexSettingsAllowed238(null,null))
  assertTrue(SamsungDex233.dexSettingsAllowed238("samsung","samsung"))
  assertTrue(SamsungDex233.dexSettingsAllowed238("unknown","Samsung"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("dex238 skipped non-samsung"))
  assertTrue(svc.contains("presentation238=standard non-samsung dex-cleanup-skipped"))
  assertTrue(svc.contains("val dex238 = dexPresentation233 && SamsungDex233.dexSettingsAllowed238()"))
  // guard precedes every settings delete in restore
  val restore=svc.substringAfter("private fun restoreDex233()")
  assertTrue(restore.indexOf("dexSettingsAllowed238") < restore.indexOf("settings delete"))
  val main=read("src/main/kotlin/org/aionlink/open/MainActivity.kt")
  assertTrue(main.contains("SamsungDexToggle233(SamsungDex233.isSamsung()"))
 }
 @Test fun dexCreateHangGuard238(){
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // bounded exec: merged stream, timeout+kill, capped reader
  assertTrue(svc.contains("redirectErrorStream(true)"))
  assertTrue(svc.contains("waitFor(timeoutMs"))
  assertTrue(svc.contains("destroyForcibly()"))
  assertTrue(svc.contains("execShell238 timeout"))
  assertFalse(svc.contains("proc.inputStream.bufferedReader().readText()"))
  // create/release serialized, light keyboard on create path
  assertTrue(svc.contains("synchronized(miniLock238)"))
  assertTrue(svc.contains("prepareKeyboard238(displayId, diagnostic = false)"))
  assertTrue(svc.contains("if (diagnostic) try {"))
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  // shell-arrival wait instead of silent Shizuku bind hang
  assertTrue(mini.contains("host238 waiting own shell"))
  assertTrue(mini.contains("code -16"))
  // watchdog + empty-reply + raw/elapsed logging + real app label
  assertTrue(mini.contains("host238 create TIMEOUT"))
  assertTrue(mini.contains("code -15"))
  assertTrue(mini.contains("code -14"))
  assertTrue(mini.contains("host238 create end pkg="))
  assertTrue(mini.contains("label238()"))
  assertFalse(mini.contains("Maps could not open"))
  // async release, no stale perf pkg
  assertTrue(mini.contains("mini-host-release238"))
  val prev=read("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt")
  assertTrue(prev.contains("preview238 pure-dex surface created"))
  assertFalse(prev.contains("Maps could not open"))
 }
}
