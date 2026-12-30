package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 221 part2: Add mini-app loading animation (dashboard.html only). */
class MiniPickLoading221Test {
  private fun dash(): String = listOf(
    "src/main/assets/carhome/dashboard.html",
    "app/src/main/assets/carhome/dashboard.html",
    "android/app/src/main/assets/carhome/dashboard.html"
  ).map(::File).first { it.exists() }.readText()

  @Test fun spinnerPaintsBeforeBridgeWork() {
    val s = dash()
    // Spinner + skeletons + animation, transform-only spin.
    assertTrue(s.contains(".mini-spinner{"))
    assertTrue(s.contains("@keyframes mini-spin{ to{ transform:rotate(360deg); } }"))
    assertTrue(s.contains(".mini-skeleton{"))
    assertTrue(s.contains("Loading apps…"))
    // Shell (spinner) is shown, then bridge work deferred past paint.
    val open = s.substringAfter("function openMiniPick(force){")
    assertTrue(open.indexOf("miniPickShell('loading'") in 0 until open.indexOf("miniPickAfterPaint"))
    assertTrue(s.contains("requestAnimationFrame(function(){ requestAnimationFrame"))
    // Rows render in chunks so the spinner keeps moving; progress label.
    assertTrue(s.contains("MINI_PICK_CHUNK=12"))
    assertTrue(s.contains("setTimeout(chunk,0)"))
    assertTrue(s.contains("'Loading apps… '+index+' of '+apps.length"))
  }

  @Test fun doubleTapGuardedAndClearsOnEveryExit() {
    val s = dash()
    // Open + add/pin both refuse while busy; tile disabled while busy.
    assertTrue(s.split("if(miniPickLoading||miniPickAdding) return;").size - 1 >= 2)
    assertTrue(s.contains("t.disabled=busy"))
    assertTrue(s.contains("row.disabled=true"))
    assertTrue(s.contains(".app-tile.mini-row-busy{ pointer-events:none; }"))
    // Success / empty / error / timeout / close all clear the busy state.
    assertTrue(s.contains("panel.setAttribute('data-state','ready')"))
    assertTrue(s.contains("panel.setAttribute('data-state','empty')"))
    assertTrue(s.contains("miniPickShell('error'"))
    assertTrue(s.contains("MINI_PICK_LOAD_TIMEOUT_MS=20000"))
    assertTrue(s.contains("MINI_PICK_ADD_TIMEOUT_MS=10000"))
    assertTrue(s.contains("Loading apps timed out"))
    assertTrue(s.contains("window.__miniPickCancel=miniPickClosePanel"))
    assertTrue(s.contains("if(window.__miniPickCancel) window.__miniPickCancel()"))
    // Adding shows its own spinner and verifies the save landed.
    assertTrue(s.contains("mini-spinner mini-spinner-sm"))
    assertTrue(s.contains("mini-app change was not saved"))
    assertTrue(s.contains("Could not update "))
  }

  @Test fun errorVsEmptyAndLabelBugsFixed() {
    val s = dash()
    // listApps: null = bridge error/missing, [] = genuinely no apps.
    assertTrue(s.contains("return Array.isArray(a)?a:null;"))
    assertTrue(s.contains("Could not load apps from your phone."))
    assertTrue(s.contains("No apps found on this phone."))
    // Old dead empty-check and wrong-label selector are gone.
    assertFalse(s.contains("if(!panel.children.length)"))
    assertFalse(s.contains("row.querySelector('.a-s').textContent"))
    assertTrue(s.contains("row.querySelector('.mini-add-state').textContent"))
    // Hooks for emulator test.
    assertTrue(s.contains("window.__miniPickTest={"))
    assertTrue(s.contains("data-state=\"closed\""))
  }
}
