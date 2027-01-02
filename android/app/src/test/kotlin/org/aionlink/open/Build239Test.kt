package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build239Test {
 private fun read(p:String)=File(p).readText()
 @Test fun shellHandshake239(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 242"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.242-research"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 242"))
  // handshake decision: fresh proceeds, stale own restarts, stale Shizuku logs+proceeds
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("241 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide(null, true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("", true))
  assertEquals(ShellHandshake239.Decision.PROCEED_STALE_LOG,
    ShellHandshake239.decide(null, false))
  val aidl=read("src/main/aidl/org/aionlink/open/IShizukuAudioService.aidl")
  // appended last so existing transaction codes never shift
  assertTrue(aidl.indexOf("prepareKeyboard226") < aidl.indexOf("serviceInfo239"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("override fun serviceInfo239()"))
  assertTrue(svc.contains("createStage239"))
  assertTrue(svc.contains("catch (t: Throwable)"))
  assertTrue(svc.contains("\"-17|"))
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  assertTrue(mini.contains("host241 shell info="))
  assertTrue(mini.contains("host241 stale own shell"))
  assertTrue(mini.contains("code -18"))
  assertTrue(mini.contains("host241 empty reply"))
  assertTrue(mini.contains("host241 retry raw="))
  // wrapped placeholder + portrait transient guard
  assertTrue(mini.contains("StaticLayout.Builder"))
  assertFalse(mini.contains("canvas.drawText(placeholderText"))
  assertTrue(mini.contains("open239 portrait transient"))
  val prev=read("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt")
  assertTrue(prev.contains("maxWidth = (resources.displayMetrics.widthPixels * 9) / 10"))
 }
}
