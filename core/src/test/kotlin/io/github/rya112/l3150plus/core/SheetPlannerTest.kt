package io.github.rya112.l3150plus.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SheetPlannerTest {
    private fun plan(pages: Int, options: LayoutOptions) =
        SheetPlanner.sheets((0 until pages).toList(), options) { false }

    @Test
    fun doubleSidedPairsPagesAndLeavesTheLastBackEmpty() {
        val sheets = plan(5, LayoutOptions(LayoutMode.DOUBLE_SIDED))
        assertEquals(listOf(0, 2, 4), sheets.map { it.front.slots[0] })
        assertEquals(listOf(1, 3, null), sheets.map { it.back?.slots?.get(0) })
    }

    @Test
    fun bookletOrderForEightPages() {
        val sheets = plan(8, LayoutOptions(LayoutMode.BOOKLET))
        assertEquals(listOf<Int?>(7, 0), sheets[0].front.slots)
        assertEquals(listOf<Int?>(1, 6), sheets[0].back!!.slots)
        assertEquals(listOf<Int?>(5, 2), sheets[1].front.slots)
        assertEquals(listOf<Int?>(3, 4), sheets[1].back!!.slots)
    }

    @Test
    fun bookletReadsInOrderForAnyLength() {
        for (count in 1..70) for (fold in listOf(0, 1, 4)) {
            val sheets = plan(count, LayoutOptions(LayoutMode.BOOKLET, sheetsPerFold = fold))
            val perFold = if (fold == 0) sheets.size else fold
            val reading = sheets.chunked(perFold).flatMap { f ->
                f.flatMap { listOf(it.front.slots[1], it.back!!.slots[0]) } +
                    f.reversed().flatMap { listOf(it.back!!.slots[1], it.front.slots[0]) }
            }
            assertEquals((0 until count).toList(), reading.filterNotNull(), "$count pages, fold $fold")
        }
    }

    @Test
    fun batchesKeepFrontsAndBacksTogether() {
        val sheets = plan(100, LayoutOptions(LayoutMode.DOUBLE_SIDED))
        val passes = SheetPlanner.passes(sheets, 20, FlipProfile())
        assertEquals(listOf(20, 20, 20, 20, 10, 10), passes.map { it.sides.size })
        assertEquals(listOf(false, true, false, true, false, true), passes.map { it.isBackPass })
        assertEquals(1, passes[1].sides.first().slots[0])
        val reversed = SheetPlanner.passes(sheets, 20, FlipProfile(reverseOrder = true))
        assertEquals(39, reversed[1].sides.first().slots[0])
    }

    @Test
    fun eightPagesTwoPerSideNeedASingleTurn() {
        val sheets = plan(8, LayoutOptions(LayoutMode.DOUBLE_SIDED, pagesPerSide = 2))
        val passes = SheetPlanner.passes(sheets, 20, FlipProfile())
        assertEquals(2, passes.size)
        assertEquals(listOf(listOf<Int?>(0, 1), listOf<Int?>(4, 5)), passes[0].sides.map { it.slots })
        assertEquals(listOf(listOf<Int?>(2, 3), listOf<Int?>(6, 7)), passes[1].sides.map { it.slots })
    }

    @Test
    fun chosenOrientationWinsOverThePages() {
        for (perSide in listOf(1, 2, 4)) for (pagesAreLandscape in listOf(false, true)) {
            fun sides(orientation: Orientation) = SheetPlanner.sheets(
                (0..7).toList(), LayoutOptions(LayoutMode.DOUBLE_SIDED, perSide, orientation = orientation),
            ) { pagesAreLandscape }.flatMap { listOfNotNull(it.front, it.back) }
            assertTrue(sides(Orientation.PORTRAIT).none { it.landscape || it.turnPages })
            assertTrue(sides(Orientation.LANDSCAPE).all { it.landscape && !it.turnPages })
            assertTrue(sides(Orientation.AUTO).all { it.landscape == (pagesAreLandscape xor (perSide == 2)) && it.turnPages })
        }
    }

    @Test
    fun blankBacksAreFedToKeepTheStackInOrder() {
        val passes = SheetPlanner.passes(plan(3, LayoutOptions(LayoutMode.DOUBLE_SIDED)), 20, FlipProfile(reverseOrder = true))
        assertTrue(passes[1].sides[0].isBlank)
        assertEquals(1, passes[1].sides[1].slots[0])
    }

    @Test
    fun aSinglePageNeedsNoFlip() {
        val passes = SheetPlanner.passes(plan(1, LayoutOptions(LayoutMode.DOUBLE_SIDED)), 20, FlipProfile())
        assertEquals(1, passes.size)
    }

    @Test
    fun copiesAreCollated() {
        val sheets = plan(2, LayoutOptions(copies = 2))
        assertEquals(listOf(0, 1, 0, 1), sheets.map { it.front.slots[0] })
    }

    @Test
    fun pageRanges() {
        assertEquals(listOf(0, 1, 2, 6, 8, 9), PageRange.parse("1-3, 7, 9-", 10))
        assertEquals(listOf(0, 1), PageRange.parse("-2", 10))
        assertEquals(listOf(0, 1, 2, 6), PageRange.parse("1-3.7", 10))
        assertEquals(10, PageRange.parse(" ", 10)?.size)
        for (bad in listOf("0", "11", "5-2", "a", "-", "1,,2", "99999999999")) assertNull(PageRange.parse(bad, 10), bad)
    }

    @Test
    fun fillingReachesEverySideAndIsOffByDefault() {
        for (mode in LayoutMode.entries) for (fill in listOf(false, true)) {
            val sides = plan(5, LayoutOptions(mode, fill = fill)).flatMap { listOfNotNull(it.front, it.back) }
            assertEquals(List(sides.size) { fill }, sides.map { it.fill })
        }
        assertEquals(false, LayoutOptions().fill)
    }
}
