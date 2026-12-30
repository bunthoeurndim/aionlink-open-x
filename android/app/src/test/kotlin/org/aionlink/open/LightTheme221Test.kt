package org.aionlink.open
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
// 221 light-mode regression: AA (auto) theme hardcoded dark surfaces and
// never consulted data-theme; System read the WebView's colour scheme
// instead of the phone; native chrome never got the theme at all.
class LightTheme221Test {
  private fun read(vararg paths: String): String =
    paths.map(::File).first { it.exists() }.readText()
  private fun dash() = read(
    "src/main/assets/carhome/dashboard.html",
    "app/src/main/assets/carhome/dashboard.html",
    "android/app/src/main/assets/carhome/dashboard.html")
  private fun kt(name: String) = read(
    "src/main/kotlin/org/aionlink/open/$name",
    "app/src/main/kotlin/org/aionlink/open/$name",
    "android/app/src/main/kotlin/org/aionlink/open/$name")

  @Test fun aaThemeHasLightOverrides() {
    val s = dash()
    assertTrue(s.contains(":root[data-theme=\"light\"] body.aa-theme{background:#f1f1f3}"))
    assertTrue(s.contains(":root[data-theme=\"light\"] body.aa-theme .rail{background:#ffffff"))
    assertTrue(s.contains(":root[data-theme=\"light\"] body.aa-theme #mediaPill"))
    // Light overrides must come after the dark AA rules they replace.
    assertTrue(s.indexOf("body.aa-theme{background:#101112}") <
      s.indexOf(":root[data-theme=\"light\"] body.aa-theme{background:#f1f1f3}"))
  }
  @Test fun systemFollowsPhoneNotWebView() {
    val s = dash()
    assertTrue(s.contains("getSystemDark"))
    assertTrue(s.contains("PhoneBridge.getSystemDark()"))
    assertTrue(kt("DashboardBridge.kt").contains("fun getSystemDark()"))
    assertTrue(kt("DashboardBridge.kt").contains("UI_MODE_NIGHT_YES"))
  }
  @Test fun nativeChromeGetsEffectiveTheme() {
    val bridge = kt("DashboardBridge.kt")
    assertTrue(bridge.contains("displayThemeListeners"))
    assertTrue(bridge.contains("fun effectiveLight"))
    assertTrue(kt("AppsPreviewActivity.kt").contains("applyNativeTheme"))
    assertTrue(kt("CarModeDisplay.kt").contains("applyNativeTheme"))
  }
}
