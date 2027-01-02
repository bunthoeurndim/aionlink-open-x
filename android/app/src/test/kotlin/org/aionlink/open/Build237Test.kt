package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build237Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun dex237Fixes(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 246"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 246"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // Standard pre-DeX: persisted restore + forced off + windowing 1
  assertTrue(svc.contains("aionlink-dex-saved240.txt"))
  assertTrue(svc.contains("dex244 standard all-dex-globals-off"))
  assertTrue(svc.contains("presentation244=standard"))
  assertTrue(svc.contains("set-display-windowing-mode -d \$displayId 1"))
  assertTrue(svc.contains("decors244=iwm-off"))
  assertFalse(svc.contains("presentation236=standard"))
  // density forced on display + readback
  assertTrue(svc.contains("wm density \$dpi -d \$displayId"))
  assertTrue(svc.contains("density237 dpi="))
  // DeX mouse injection, Standard finger
  assertTrue(svc.contains("TOOL_TYPE_MOUSE"))
  assertTrue(svc.contains("SOURCE_MOUSE"))
  assertTrue(svc.contains("BUTTON_PRIMARY"))
  assertTrue(svc.contains("SOURCE_KEYBOARD"))
  val preview=read("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt")
  assertTrue(preview.contains("preview237 display size"))
  assertTrue(preview.contains("applyPreviewScale237"))
  assertTrue(preview.contains("pure-dex resized"))
 }
}
