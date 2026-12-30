package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build218Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  private fun kt(name:String)=read("src/main/kotlin/org/aionlink/open/$name")
  @Test fun showValidatesActualViewState(){
    val stage=kt("StageOverlay.kt")
    val show=stage.substringAfter("fun show(x:").substringBefore("fun hide()")
    // No trusting bookkeeping: same-placement early return only when
    // the real view is VISIBLE, alpha 1, unparked at the wanted rect.
    assertFalse(show.contains("if (wasVisible && lastPlacement"))
    assertTrue(show.contains("alreadyShown"))
    assertTrue(show.contains("view.visibility == View.VISIBLE"))
    assertTrue(show.contains("view.alpha == 1f"))
    assertTrue(show.contains("lp.width == wantW")); assertTrue(show.contains("lp.height == wantH"))
    assertTrue(show.contains("lp.leftMargin == mLeft")); assertTrue(show.contains("lp.topMargin == mTop"))
    assertTrue(show.contains("view.translationY = 0f"))
    // Mini gating kept: clickableOnShow=false leaves clickable to view.
    assertTrue(show.contains("if (clickableOnShow) view.isClickable = true"))
    // Parking kept (217): INVISIBLE 1x1 off-screen, no GONE in keep-alive.
    val hide=stage.substringAfter("fun hideKeepAlive()").substringBefore("fun release()")
    assertFalse(hide.contains("View.GONE")); assertTrue(hide.contains("View.INVISIBLE"))
    assertTrue(hide.contains("FrameLayout.LayoutParams(1, 1)"))
  }
  @Test fun openForceRestoresAndClickableOnlyReady(){
    val mini=kt("MiniApp.kt")
    val open=mini.substringAfter("fun open(pkg: String").substringBefore("/** Hide but keep")
    assertTrue(open.contains("captureShownLayout()"))
    assertTrue(open.contains("isParked(layoutParams)"))
    assertTrue(open.contains("lastShownLayout"))
    assertTrue(open.contains("visibility = VISIBLE")); assertTrue(open.contains("alpha = 1f"))
    assertTrue(open.contains("translationX = 0f")); assertTrue(open.contains("translationY = 0f"))
    assertTrue(open.contains("isClickable = isReady"))
    assertTrue(open.contains("open \$pkg restored: \$auditState"))
    val close=mini.substringAfterLast("fun close()").substringBefore("fun destroy()")
    assertFalse(close.contains("visibility = GONE")); assertTrue(close.contains("INVISIBLE"))
    assertTrue(close.contains("captureShownLayout()"))
    assertTrue(close.contains("close parked: \$auditState"))
    // Host result arms clickable only when ready, never wanted alone.
    assertTrue(mini.contains("isClickable = isReady"))
    assertFalse(mini.contains("isClickable = wanted"))
    // Audit/log carries visibility, alpha and rect.
    assertTrue(mini.contains("rect=\$left,\$top")); assertTrue(mini.contains("layout="))
  }
  @Test fun hideAlsoClosesViewPreviewAndCar(){
    assertTrue(kt("AppsPreviewActivity.kt").contains("miniViews[p]?.close()"))
    assertTrue(kt("CarModeDisplay.kt").contains("miniViews[p]?.close()"))
    val gradle=read("build.gradle.kts")
    assertTrue(gradle.contains("versionCode = 219"))
    assertTrue(gradle.contains("0.42.0.219-research"))
  }
}
