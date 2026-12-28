package io.github.rya112.l3150plus.cli

import io.github.rya112.l3150plus.core.Affine
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.LayoutOptions
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.NetworkPrinter
import io.github.rya112.l3150plus.core.Orientation
import io.github.rya112.l3150plus.core.PageRange
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Pass
import io.github.rya112.l3150plus.core.Placement
import io.github.rya112.l3150plus.core.PrintJob
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.Quality
import io.github.rya112.l3150plus.core.SheetPlanner
import io.github.rya112.l3150plus.core.Side
import io.github.rya112.l3150plus.core.SideRenderer
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.rendering.RenderDestination
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import kotlin.system.exitProcess

private const val USAGE = """l3150plus - print PDFs on an Epson L3150 from the command line

usage: l3150plus FILE.pdf TARGET [options]

target (pick one):
  --host IP            printer on the local network, e.g. --host 192.168.0.50
  --usb DEVICE         printer on a USB cable, e.g. --usb /dev/usb/lp0
  --output FILE        write the print stream to FILE-1.prn, FILE-2.prn...
  --preview DIR        write each printed side as a PNG, without printing

options:
  --mode MODE          single (default), duplex or booklet
  --per-side N         1, 2 or 4 pages per side
  --orientation O      auto (default), portrait or landscape
  --fold N             booklet: sheets folded together (0 = all)
  --pages RANGE        e.g. 1-3,7,10-
  --copies N
  --batch N            sheets per flip, 1 to 30 (default 20)
  --paper SIZE         ${"$"}PAPERS
  --media TYPE         ${"$"}MEDIA
  --quality Q          draft, standard or high
  --gray               no colour
  --slow               one-direction printing
  --brightness N       -128 to 127 (default 0), experimental
  --contrast N         -128 to 127 (default 0), experimental
  --reverse-order      the flipped stack feeds from the last sheet
  --rotate-back        turn the second side upside down
"""

private class UsageException(message: String) : Exception(message)

fun main(args: Array<String>) {
    try {
        run(args.toList())
    } catch (e: UsageException) {
        System.err.println("error: ${e.message}\n")
        System.err.println(usage())
        exitProcess(2)
    } catch (e: IOException) {
        System.err.println("error: ${e.message ?: e.javaClass.simpleName}")
        exitProcess(1)
    }
}

private fun usage() = USAGE
    .replace("\$PAPERS", Paper.values().joinToString { it.name.lowercase() })
    .replace("\$MEDIA", Media.values().joinToString { it.name.lowercase() })

private fun run(args: List<String>) {
    if (args.isEmpty() || "--help" in args) return println(usage())
    val flags = setOf("--gray", "--slow", "--reverse-order", "--rotate-back")
    val valued = setOf(
        "--host", "--usb", "--output", "--preview", "--mode", "--per-side", "--orientation", "--fold", "--pages",
        "--copies", "--batch", "--paper", "--media", "--quality", "--brightness", "--contrast",
    )
    val options = mutableMapOf<String, String>()
    var file: File? = null
    var i = 0
    while (i < args.size) {
        val arg = args[i++]
        when {
            arg in flags -> options[arg] = ""
            arg in valued -> options[arg] = args.getOrNull(i++) ?: throw UsageException("$arg needs a value")
            arg.startsWith("--") -> throw UsageException("unknown option $arg")
            file == null -> file = File(arg)
            else -> throw UsageException("only one file can be printed at a time")
        }
    }
    val input = file ?: throw UsageException("no file given")
    if (!input.isFile) throw UsageException("$input does not exist")
    val targets = listOf("--host", "--usb", "--output", "--preview").filter { it in options }
    if (targets.size != 1) throw UsageException("pick exactly one target")

    fun number(name: String, default: Int, range: IntRange) = options[name]?.let {
        it.toIntOrNull()?.takeIf { n -> n in range } ?: throw UsageException("$name must be ${range.first} to ${range.last}")
    } ?: default

    val settings = PrintSettings(
        paper = choice(options["--paper"], Paper.A4),
        media = choice(options["--media"], Media.PLAIN),
        quality = choice(options["--quality"], Quality.STANDARD),
        grayscale = "--gray" in options,
        slow = "--slow" in options,
        brightness = number("--brightness", 0, PrintSettings.TONE_RANGE),
        contrast = number("--contrast", 0, PrintSettings.TONE_RANGE),
    )
    val layout = LayoutOptions(
        mode = when (options["--mode"] ?: "single") {
            "single" -> LayoutMode.SINGLE_SIDED
            "duplex" -> LayoutMode.DOUBLE_SIDED
            "booklet" -> LayoutMode.BOOKLET
            else -> throw UsageException("unknown mode ${options["--mode"]}")
        },
        pagesPerSide = number("--per-side", 1, 1..4).also { if (it == 3) throw UsageException("--per-side must be 1, 2 or 4") },
        orientation = choice(options["--orientation"], Orientation.AUTO),
        copies = number("--copies", 1, 1..99),
        sheetsPerFold = number("--fold", 0, 0..30),
    )
    val flip = FlipProfile(reverseOrder = "--reverse-order" in options, rotateBack = "--rotate-back" in options)

    Loader.loadPDF(input).use { document ->
        val pages = PageRange.parse(options["--pages"].orEmpty(), document.numberOfPages)
            ?: throw UsageException("invalid page range, the file has ${document.numberOfPages} pages")
        val renderer = PdfSideRenderer(document, settings.paper, flip)
        val sheets = SheetPlanner.sheets(pages, layout, renderer::isLandscape)
        val passes = SheetPlanner.passes(sheets, number("--batch", 20, 1..30), flip)
        println("${pages.size} pages on ${sheets.size} sheets")
        options["--preview"]?.let { return@use preview(passes, renderer, settings.paper, File(it)) }
        passes.forEachIndexed { index, pass ->
            if (index > 0) {
                println(
                    if (pass.isBackPass) "Wait until all ${pass.sides.size} sheets are out. Then put the stack back in the feeder with the blank side facing you, then press Enter."
                    else "Wait until every sheet is out. Then take the finished sheets away and load blank paper, then press Enter.",
                )
                readlnOrNull() ?: throw IOException("Stopped before batch ${pass.batch}")
            }
            println("Batch ${pass.batch}/${pass.batchCount}, ${if (pass.isBackPass) "backs" else "fronts"}")
            sendPass(pass, index, options, settings, renderer)
        }
    }
}

private inline fun <reified T : Enum<T>> choice(text: String?, default: T): T =
    if (text == null) default else enumValues<T>().find { it.name.equals(text, ignoreCase = true) }
        ?: throw UsageException("unknown value $text")

private fun sendPass(pass: Pass, index: Int, options: Map<String, String>, settings: PrintSettings, renderer: SideRenderer) {
    val progress = { sent: Int -> println("  sent $sent/${pass.sides.size}") }
    val host = options["--host"]
    if (host != null) {
        val socket = NetworkPrinter.connect(NetworkPrinter.localAddress(host))
        socket.use {
            PrintJob.send(it.getOutputStream().buffered(1 shl 16), settings, pass.sides, renderer, onSideSent = progress)
            NetworkPrinter.finish(it)
        }
    } else {
        val path = options["--usb"] ?: "${options["--output"]}-${index + 1}.prn"
        File(path).outputStream().buffered(1 shl 16).use {
            PrintJob.send(it, settings, pass.sides, renderer, onSideSent = progress)
        }
    }
}

private fun preview(passes: List<Pass>, renderer: SideRenderer, paper: Paper, directory: File) {
    directory.mkdirs()
    val w = paper.printableWidthPx
    val h = paper.printableHeightPx
    val pixels = IntArray(w * h)
    var n = 0
    for (pass in passes) for (side in pass.sides) {
        renderer.render(side, w, 0, h, pixels)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, w, h, pixels, 0, w)
        val name = "%03d-batch%d-%s.png".format(++n, pass.batch, if (pass.isBackPass) "back" else "front")
        ImageIO.write(image, "png", File(directory, name))
    }
    println("$n sides written to $directory")
}

private class PdfSideRenderer(private val document: PDDocument, private val paper: Paper, flip: FlipProfile) : SideRenderer {
    private val pdf = PDFRenderer(document)
    private val placement = Placement(paper, flip)
    private var cachedSide: Side? = null
    private val image = BufferedImage(paper.printableWidthPx, paper.printableHeightPx, BufferedImage.TYPE_INT_RGB)

    fun isLandscape(page: Int): Boolean = size(page).let { (w, h) -> w > h }

    private fun size(page: Int): Pair<Double, Double> {
        val p = document.getPage(page)
        val w = p.cropBox.width.toDouble()
        val h = p.cropBox.height.toDouble()
        return if (p.rotation % 180 == 0) w to h else h to w
    }

    override fun render(side: Side, width: Int, top: Int, rows: Int, pixels: IntArray) {
        if (cachedSide != side) {
            paint(side)
            cachedSide = side
        }
        image.getRGB(0, top, width, rows, pixels, 0, width)
    }

    private fun paint(side: Side) {
        val g = image.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, image.width, image.height)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        side.slots.forEachIndexed { slot, page ->
            if (page == null) return@forEachIndexed
            val (w, h) = size(page)
            val layer = g.create() as java.awt.Graphics2D
            val clip = placement.clip(side, slot)
            layer.clip(Rectangle2D.Double(clip.left, clip.top, clip.right - clip.left, clip.bottom - clip.top))
            layer.transform(placement.transform(side, slot, w, h).toAwt())
            layer.background = Color.WHITE
            pdf.renderPageToGraphics(page, layer, 1f, 1f, RenderDestination.PRINT)
            layer.dispose()
        }
        g.dispose()
    }

    private fun Affine.toAwt() = AffineTransform(a, b, c, d, e, f)
}
