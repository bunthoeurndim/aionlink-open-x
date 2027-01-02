package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build244Test {
 private fun read(p:String)=File(p).readText()
 @Test fun standardSeparatedFromDex244(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 245"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.245-research"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 245"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // Standard: no decors flag at creation, decors explicitly off
  val std=miniDisplayFlags233(37,false)
  assertTrue(std and 512 == 0); assertTrue(std and 131072 == 0); assertTrue(std and 1 == 0)
  val std34=miniDisplayFlags233(34,false)
  assertTrue(std34 and 512 == 0)
  assertTrue(svc.contains("decors244=iwm-off shouldShow="))
  assertTrue(svc.contains("presentation244=standard"))
  assertTrue(svc.contains("setSystemDecors233(displayId, false)"))
  assertTrue(svc.contains("setSystemDecors233(displayId, miniDex237)"))
  // every DeX global deleted in Standard
  for (k in listOf("dex_on_external_display","force_desktop_mode_on_external_displays",
    "enable_freeform_support","enable_non_resizable_multi_window",
    "taskbar_recent_apps_enabled","taskbar_max_recent_count",
    "override_desktop_mode_features"))
    assertTrue(k, svc.contains(k))
  assertTrue(svc.contains("dex244 standard all-dex-globals-off"))
  // DeX current unchanged: decors+content-switch, taskbar, split
  val dex=miniDisplayFlags233(37,true)
  assertTrue(dex and 512 == 0); assertTrue(dex and 131072 != 0) // 245 restore 241 caption; assertTrue(dex and 1 != 0)
  assertTrue(svc.contains("decors243=iwm-set"))
  assertTrue(svc.contains("split243 windowing="))
  // caption/title bar: override on in DeX, IWM lookup robust,
  // freeform launch only when miniDex237
  assertTrue(svc.contains("caption244 override="))
  assertTrue(svc.contains("findMethod245"))
  assertTrue(svc.contains("checkService"))
  assertTrue(svc.contains("setLaunchWindowingMode"))
  // locked taskbar: insecure-keyguard decors on DeX / off Standard,
  // delayed re-asserts, flags/group proof, always-unlocked retained
  assertTrue(svc.contains("setShouldShowWithInsecureKeyguard"))
  assertTrue(svc.contains("insecureKeyguard244="))
  assertTrue(svc.contains("decors244-delayed"))
  assertTrue(svc.contains("flags244="))
  assertTrue(dex and 4096 != 0); assertTrue(dex and 2048 != 0)
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("245 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("243 pid=1 stage=none", true))
  assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
 }
}
