package io.github.rya112.l3150plus.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlacementTest {
    private val w = Paper.A4.printableWidthPx
    private val h = Paper.A4.printableHeightPx

    /** Where the centre and the "up" direction of a page end up on the sheet. */
    private fun locate(side: Side, slot: Int, flip: FlipProfile = FlipProfile()): Pair<Pair<Double, Double>, String> {
        val t = Placement(w, h, flip).transform(side, slot, 595.0, 842.0)
        val (x0, y0) = t.map(297.5, 421.0)
        val (x1, y1) = t.map(297.5, 0.0)
        val up = when {
            y1 < y0 - 1 -> "top"
            y1 > y0 + 1 -> "bottom"
            x1 > x0 -> "right"
            else -> "left"
        }
        return Pair(x0, y0) to up
    }

    @Test
    fun bookletPagesBackOntoEachOther() {
        val front = Side(listOf(7, 0), landscape = true, isBack = false)
        val back = Side(listOf(1, 6), landscape = true, isBack = true)
        val (frontPos, frontUp) = locate(front, 1) // page 1
        val (backPos, backUp) = locate(back, 0) // page 2
        // Turning the sheet over mirrors x, so equal heights mean the same half of the sheet.
        assertEquals(frontPos.second, backPos.second, 1.0)
        assertEquals("right" to "left", frontUp to backUp)
    }

    @Test
    fun rotateBackTurnsOnlyTheBack() {
        val flip = FlipProfile(rotateBack = true)
        assertEquals("top", locate(Side(listOf(0), false, isBack = false), 0, flip).second)
        assertEquals("bottom", locate(Side(listOf(0), false, isBack = true), 0, flip).second)
    }

    @Test
    fun uprightPagesAreNotTurned() {
        // A portrait page on a landscape side: its top must face the reading direction.
        val front = Side(listOf(0), landscape = true, isBack = false, turnPages = false)
        assertEquals("right", locate(front, 0).second)
        assertEquals("left", locate(front.copy(isBack = true), 0).second)
        // Two pages on a portrait side are stacked, the first one on top.
        val stacked = Side(listOf(0, 1), landscape = false, isBack = false, turnPages = false)
        assertEquals("top", locate(stacked, 0).second)
        assertTrue(locate(stacked, 0).first.second < locate(stacked, 1).first.second)
    }

    @Test
    fun pagesStayInsideTheirSlot() {
        for (count in listOf(1, 2, 4)) for (landscape in listOf(false, true)) for (back in listOf(false, true)) {
            for ((pw, ph) in listOf(595.0 to 842.0, 842.0 to 595.0, 500.0 to 500.0, 100.0 to 2000.0)) {
                val side = Side(List(count) { it }, landscape, back, turnPages = pw < 600)
                val placement = Placement(w, h, FlipProfile(rotateBack = back))
                for (slot in 0 until count) {
                    val t = placement.transform(side, slot, pw, ph)
                    val clip = placement.clip(side, slot)
                    for ((x, y) in listOf(0.0 to 0.0, pw to 0.0, 0.0 to ph, pw to ph)) {
                        val (px, py) = t.map(x, y)
                        assertTrue(px >= clip.left - 0.01 && px <= clip.right + 0.01, "$side $pw")
                        assertTrue(py >= clip.top - 0.01 && py <= clip.bottom + 0.01, "$side $ph")
                    }
                    assertTrue(clip.left >= -0.01 && clip.right <= w + 0.01 && clip.bottom <= h + 0.01)
                }
            }
        }
    }

    @Test
    fun filledPagesCoverTheirSlotWithoutStretching() {
        val shapes = listOf(1600.0 to 1200.0, 1200.0 to 1600.0, 1000.0 to 1000.0, 4000.0 to 500.0)
        for (count in listOf(1, 2, 4)) for (landscape in listOf(false, true)) for (back in listOf(false, true)) {
            for (turn in listOf(false, true)) for ((pw, ph) in shapes) {
                val side = Side(List(count) { it }, landscape, back, turn, fill = true)
                val placement = Placement(w, h, FlipProfile(rotateBack = back))
                for (slot in 0 until count) {
                    val what = "$side $pw x $ph"
                    val t = placement.transform(side, slot, pw, ph)
                    val clip = placement.clip(side, slot)
                    val (x1, y1) = t.map(0.0, 0.0)
                    val (x2, y2) = t.map(pw, ph)
                    val left = clip.left - minOf(x1, x2)
                    val right = maxOf(x1, x2) - clip.right
                    val top = clip.top - minOf(y1, y2)
                    val bottom = maxOf(y1, y2) - clip.bottom
                    // Nothing is left white, both edges lose the same and one direction loses nothing.
                    assertTrue(minOf(left, right, top, bottom) > -0.01, what)
                    assertEquals(left, right, 0.01, what)
                    assertEquals(top, bottom, 0.01, what)
                    assertEquals(0.0, minOf(left, top), 0.01, what)
                    assertEquals(t.a * t.a + t.b * t.b, t.c * t.c + t.d * t.d, 1e-9, what)
                }
            }
        }
    }
}
