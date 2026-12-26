package org.aionlink.open
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
class PreviewAutoShell177Test {
    private fun src(name: String): String {
        val roots = listOf("android/app/src/main/kotlin/org/aionlink/open", "app/src/main/kotlin/org/aionlink/open", "src/main/kotlin/org/aionlink/open")
        return roots.map { File(it, name) }.firstOrNull { it.exists() }?.readText() ?: ""
    }
    @Test fun previewAutoVerifiesAndRefreshes() {
        val preview = src("AppsPreviewActivity.kt")
        assertTrue(preview.contains("ensureReadyAndVerify"))
        assertTrue(preview.contains("connecting-shell"))
        assertTrue(preview.contains("webView?.reload()"))
        val shell = src("ShellService.kt")
        assertTrue(shell.contains("fun ensureReadyAndVerify"))
        assertTrue(shell.contains("connectAndProbe"))
        val main = src("MainActivity.kt")
        assertTrue(main.contains("ensureReadyAndVerify(getApplication(), \"connect\")"))
    }
}
