package io.github.rya112.l3150plus.core

enum class LayoutMode { SINGLE_SIDED, DOUBLE_SIDED, BOOKLET }

/** How a side is read. AUTO follows the pages and turns them to use the paper best. */
enum class Orientation { AUTO, PORTRAIT, LANDSCAPE }

/**
 * One face of a sheet. [slots] holds zero-based document pages in reading order; null is an
 * empty slot. A side with no pages at all is fed through the printer blank.
 */
data class Side(
    val slots: List<Int?>,
    val landscape: Boolean,
    val isBack: Boolean,
    /** Pages lying across their slot may be turned. False keeps them upright, only scaled. */
    val turnPages: Boolean = true,
    /** Pages cover their whole slot, and what is left over is cut. False shows them entirely. */
    val fill: Boolean = false,
) {
    val isBlank: Boolean get() = slots.all { it == null }
}

data class Sheet(val front: Side, val back: Side?)

data class LayoutOptions(
    val mode: LayoutMode = LayoutMode.SINGLE_SIDED,
    /** 1, 2 or 4. Ignored for booklets, which always have two pages per side. */
    val pagesPerSide: Int = 1,
    val copies: Int = 1,
    /** Ignored for booklets, which are always landscape. */
    val orientation: Orientation = Orientation.AUTO,
    /** Sheets folded together in a booklet; 0 puts the whole document in one fold. */
    val sheetsPerFold: Int = 0,
    /** Covers the paper by cutting the edges of the pages. Meant for photos. */
    val fill: Boolean = false,
) {
    init {
        require(pagesPerSide == 1 || pagesPerSide == 2 || pagesPerSide == 4)
        require(copies in 1..99)
        require(sheetsPerFold >= 0)
    }
}

/** How the paper behaves when the user puts a printed stack back in the feeder. */
data class FlipProfile(
    /** The last sheet of the stack is fed first on the second pass. */
    val reverseOrder: Boolean = false,
    /** The second side comes out upside down and must be turned to compensate. */
    val rotateBack: Boolean = false,
)

/** Sides sent to the printer without the user touching the paper. */
data class Pass(
    val batch: Int,
    val batchCount: Int,
    val isBackPass: Boolean,
    val sides: List<Side>,
)

object SheetPlanner {
    /**
     * Arranges [pages] on sheets.
     * @param isLandscape tells whether a document page is wider than it is tall.
     */
    fun sheets(pages: List<Int>, options: LayoutOptions, isLandscape: (Int) -> Boolean): List<Sheet> {
        if (pages.isEmpty()) return emptyList()
        val oneCopy = when (options.mode) {
            LayoutMode.BOOKLET -> booklet(pages, options.sheetsPerFold, options.fill)
            else -> flat(pages, options, isLandscape)
        }
        return List(options.copies) { oneCopy }.flatten()
    }

    /**
     * Splits [sheets] into printer passes. Double-sided work runs in batches of [batchSize]
     * sheets: all fronts, flip, all backs. A misfeed therefore spoils one batch at most.
     */
    fun passes(sheets: List<Sheet>, batchSize: Int, flip: FlipProfile): List<Pass> {
        require(batchSize > 0)
        if (sheets.isEmpty()) return emptyList()
        if (sheets.all { it.back == null }) return listOf(Pass(1, 1, false, sheets.map { it.front }))

        val batches = sheets.chunked(batchSize)
        return batches.flatMapIndexed { i, batch ->
            val fronts = Pass(i + 1, batches.size, false, batch.map { it.front })
            // Blank backs are still fed, otherwise the stack would lose its order.
            val backs = batch.map { it.back ?: Side(listOf(null), landscape = false, isBack = true) }
            if (backs.all { it.isBlank }) return@flatMapIndexed listOf(fronts)
            listOf(fronts, Pass(i + 1, batches.size, true, if (flip.reverseOrder) backs.reversed() else backs))
        }
    }

    private fun flat(pages: List<Int>, options: LayoutOptions, isLandscape: (Int) -> Boolean): List<Sheet> {
        val n = options.pagesPerSide
        val duplex = options.mode == LayoutMode.DOUBLE_SIDED
        val groups = pages.chunked(n) { chunk -> List(n) { chunk.getOrNull(it) } }
        fun side(slots: List<Int?>, back: Boolean): Side {
            val sourceLandscape = slots.firstNotNullOfOrNull { it }?.let(isLandscape) ?: false
            val landscape = when (options.orientation) {
                // Two pages share a side by turning the sheet; one or four keep the page direction.
                Orientation.AUTO -> sourceLandscape xor (n == 2)
                Orientation.PORTRAIT -> false
                Orientation.LANDSCAPE -> true
            }
            return Side(slots, landscape, isBack = back, turnPages = options.orientation == Orientation.AUTO, fill = options.fill)
        }
        if (!duplex) return groups.map { Sheet(side(it, false), null) }
        return groups.chunked(2) { pair -> Sheet(side(pair[0], false), pair.getOrNull(1)?.let { side(it, true) }) }
    }

    private fun booklet(pages: List<Int>, sheetsPerFold: Int, fill: Boolean): List<Sheet> {
        val perFold = if (sheetsPerFold == 0) pages.size + 3 else sheetsPerFold * 4
        return pages.chunked(perFold).flatMap { fold ->
            val total = (fold.size + 3) / 4 * 4
            fun page(i: Int) = fold.getOrNull(i)
            (0 until total / 4).map { s ->
                Sheet(
                    front = Side(listOf(page(total - 1 - 2 * s), page(2 * s)), landscape = true, isBack = false, fill = fill),
                    back = Side(listOf(page(2 * s + 1), page(total - 2 - 2 * s)), landscape = true, isBack = true, fill = fill),
                )
            }
        }
    }
}
