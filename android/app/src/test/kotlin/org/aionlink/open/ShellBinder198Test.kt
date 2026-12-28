package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellBinder198Test {
 @Test fun providerDirectPullGuards(){
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("class ShellBinderProvider"))
  assertTrue(svc.contains("onBinderReceived"))
  assertTrue(svc.contains("content://$pkg.shellbinder") || svc.contains(".shellbinder"))
  assertTrue(svc.contains("provider call"))
  assertTrue(svc.contains("binder intake source="))
  val man=File("src/main/AndroidManifest.xml").readText()
  assertTrue(man.contains("ShellBinderProvider"))
  assertTrue(man.contains(".shellbinder"))
 }
}
