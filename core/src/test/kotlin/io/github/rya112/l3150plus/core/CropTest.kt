package io.github.rya112.l3150plus.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CropTest {
    private val crop = Crop(1_000, 2_000, 5_000, 9_000)

    @Test
    fun turnsWithThePage() {
        // The top of the page goes to the right, so the 1000 left at the bottom are now at the left.
        assertEquals(Crop(1_000, 1_000, 8_000, 5_000), crop.turned(1))
        assertEquals(Crop(5_000, 1_000, 9_000, 8_000), crop.turned(2))
        assertEquals(crop, crop.turned(1).turned(3))
        assertEquals(crop, crop.turned(4))
        assertTrue(Crop().turned(1).isWhole)
    }

    @Test
    fun aCornerMovesTwoSides() {
        assertEquals(Crop(1_500, 1_500, 5_000, 9_000), crop.dragged(setOf(Edge.LEFT, Edge.TOP), 500, -500))
        assertEquals(crop.copy(right = 6_000), crop.dragged(setOf(Edge.RIGHT), 1_000, 4_000))
    }

    @Test
    fun staysInsideThePageAndLargeEnoughToGrab() {
        assertEquals(Crop(0, 0, 5_000, 9_000), crop.dragged(setOf(Edge.LEFT, Edge.TOP), -90_000, -90_000))
        assertEquals(crop.copy(left = 4_500), crop.dragged(setOf(Edge.LEFT), 90_000, 0))
        assertEquals(crop.copy(bottom = 2_500), crop.dragged(setOf(Edge.BOTTOM), 0, -90_000))
    }

    @Test
    fun movingKeepsTheSize() {
        assertEquals(Crop(6_000, 3_000, 10_000, 10_000), crop.dragged(Edge.entries.toSet(), 90_000, 90_000))
        assertEquals(Crop(0, 0, 4_000, 7_000), crop.dragged(Edge.entries.toSet(), -90_000, -90_000))
    }

    @Test
    fun coversTheRightPixels() {
        assertEquals(PixelArea(254, 700, 1018, 2453), crop.pixels(2544, 3504))
        assertEquals(PixelArea(0, 0, 2544, 3504), Crop().pixels(2544, 3504))
        assertEquals(1, Crop(0, 0, 500, 500).pixels(3, 3).width)
    }

    @Test
    fun refusesPartsOutsideThePage() {
        assertFailsWith<IllegalArgumentException> { Crop(right = Crop.SIZE + 1) }
        assertFailsWith<IllegalArgumentException> { Crop(left = 5_000, right = 4_000) }
    }
}
