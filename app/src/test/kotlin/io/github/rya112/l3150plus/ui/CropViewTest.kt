package io.github.rya112.l3150plus.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.rya112.l3150plus.core.Edge
import kotlin.test.Test
import kotlin.test.assertEquals

class CropViewTest {
    private val area = Rect(100f, 100f, 500f, 800f)
    private fun grab(x: Float, y: Float, area: Rect = this.area) = grabbed(Offset(x, y), area, 30f)

    @Test
    fun takesTheCornerSideOrWholeAreaUnderTheFinger() {
        assertEquals(setOf(Edge.LEFT, Edge.TOP), grab(90f, 110f))
        assertEquals(setOf(Edge.RIGHT), grab(510f, 400f))
        assertEquals(setOf(Edge.BOTTOM), grab(300f, 780f))
        assertEquals(Edge.entries.toSet(), grab(300f, 400f))
    }

    @Test
    fun ignoresAFingerFarAway() = assertEquals(emptySet(), grab(20f, 400f))

    @Test
    fun aSmallAreaCanStillGrow() = assertEquals(setOf(Edge.RIGHT, Edge.BOTTOM), grab(125f, 125f, Rect(100f, 100f, 130f, 130f)))
}
