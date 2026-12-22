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
    private val home = UiState(printer = PrinterTarget.Usb)
    private fun report(phone: Boolean, ann: Boolean, ans: Boolean) = WifiReport(WifiFindings(phone, false, ann, ans), if (ann) PrinterTarget.Wifi("192.168.15.40", "EPSON L3150 Series") else null)
    private fun tap(vararg t: String) = t.forEach { rule.onNodeWithText(it).performScrollTo().performClick(); rule.waitForIdle() }
    @Test fun a_start() = shot("a_start") { StartScreen(home, it, {}, {}) }
    @Test fun b_help() = shot("b_help") { HelpScreen(home, it) }
    @Test fun c_lost() = shot("c_lost") { HelpScreen(home.copy(wifiReport = report(true, false, false), usbStatus = UsbStatus.READY), it) }
    @Test fun d_ok() = shot("d_ok") { HelpScreen(home.copy(wifiReport = report(true, true, true)), it) }
    @Test fun e_question() = shot("e_question", { tap("Troquei a senha ou o roteador") }) { HelpScreen(home, it) }
    @Test fun f_wps3() = shot("f_wps3", { tap("Troquei a senha ou o roteador", "Sim, tem", "Próximo", "Próximo") }) { HelpScreen(home, it) }
    @Test fun g_wps4() = shot("g_wps4", { tap("Troquei a senha ou o roteador", "Sim, tem", "Próximo", "Próximo", "Próximo") }) { HelpScreen(home, it) }
    @Test fun h_nowps() = shot("h_nowps", { tap("Troquei a senha ou o roteador", "Não, ou não sei") }) { HelpScreen(home, it) }
    @Test fun i_stopped() = shot("i_stopped") { ProgressScreen(PrintState.Stopped(ui(duplex).passes[0], 0, Problem.UNREACHABLE), it) }
    @Test @Config(sdk = [34], qualifiers = "pt-rBR-w360dp-h640dp-night-mdpi", fontScale = 1.3f) fun j_small() = shot("j_small", { tap("Troquei a senha ou o roteador", "Sim, tem", "Próximo", "Próximo") }) { HelpScreen(home, it) }
}
