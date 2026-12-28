package io.github.rya112.l3150plus.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class TapCounterTest {
    private fun taps(vararg times: Long) = TapCounter().let { counter -> times.map { counter.tap(it) } }

    @Test
    fun fiveQuickTapsAreNeeded() {
        assertEquals(listOf(false, false, false, false, true, false), taps(0, 200, 400, 600, 800, 1_000))
    }

    @Test
    fun slowTapsStartAgain() {
        assertEquals(listOf(false, false, false, false, false), taps(0, 200, 400, 600, 5_000))
    }
}
