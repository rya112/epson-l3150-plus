package io.github.rya112.l3150plus
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.rya112.l3150plus.core.*
import io.github.rya112.l3150plus.document.*
import io.github.rya112.l3150plus.printer.*
import io.github.rya112.l3150plus.ui.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.*
import java.io.File

class EightPages : DocumentSource by FlipTestDocument("Apostila de espanhol.pdf") { override val pageCount = 8 }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pt-rBR-w390dp-h844dp-mdpi")
class Shots {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as PlusApp
    private val doc = EightPages()
    private fun set(o: Any, n: String, v: Any?) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.set(o, v)
    private fun ui(l: LayoutOptions): UiState {
        val sheets = SheetPlanner.sheets((0..7).toList(), l) { false }
        return UiState(documentName = doc.name, documentId = 1, pageCount = 8, layout = l, sheets = sheets,
            passes = SheetPlanner.passes(sheets, 20, FlipProfile()), printer = PrinterTarget.Usb)
    }
    private val duplex = LayoutOptions(LayoutMode.DOUBLE_SIDED, 2)
    private fun shot(name: String, act: () -> Unit = {}, content: @Composable (MainViewModel) -> Unit) {
        val vm = MainViewModel(app); set(vm, "document", doc)
        val job = ui(duplex); set(app.engine, "job", JobRequest(doc, PrintSettings(), job.passes, FlipProfile(), PrinterTarget.Usb))
        rule.setContent { PlusTheme { content(vm) } }
        rule.waitForIdle(); Thread.sleep(2500); rule.waitForIdle(); act(); rule.waitForIdle()
        val root = rule.activity.window.decorView
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread {
            val c = android.graphics.Canvas(b); root.draw(c)
            org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.draw(c)
        }
        File("shots").mkdirs(); File("shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun a_setup() = shot("a_setup") { SetupScreen(ui(duplex), it) }
    @Test fun b_back() = shot("b_portrait_back", { rule.onNodeWithText("Ver o verso").performClick(); rule.waitForIdle(); Thread.sleep(2500) }) { SetupScreen(ui(duplex.copy(orientation = Orientation.PORTRAIT)), it) }
    @Test fun c_orient() = shot("c_orient", { rule.onNodeWithText("Orientação").performClick(); Thread.sleep(500) }) { SetupScreen(ui(duplex), it) }
    @Test fun d_printing() = shot("d_printing") { rule.mainClock.autoAdvance = true; ProgressScreen(PrintState.Printing(ui(duplex).passes[0], 1, false), it) }
    @Test fun e_wait() = shot("e_wait") { val p = ui(duplex).passes; ProgressScreen(PrintState.WaitingForPaper(p[0], p[1]), it) }
    @Test fun f_flip() = shot("f_flip") { FlipScreen(ui(duplex).passes[1], it) }
    private fun tap(vararg t: String) = t.forEach { rule.onNodeWithText(it).performScrollTo().performClick(); rule.waitForIdle() }
    @Test fun g_codes() = shot("g_codes", { tap("A impressora não conecta", "E-5") }) { HelpScreen(UiState(printer = PrinterTarget.Usb), it) }
    @Test @Config(sdk = [34], qualifiers = "pt-rBR-w390dp-h844dp-night-mdpi") fun h_dark() = shot("h_dark") { SetupScreen(ui(duplex), it) }
    @Test fun i_printer() = shot("i_printer") { PrinterScreen(ui(duplex), it) }
}
