package io.github.rya112.l3150plus.core

/** Sides of a [Crop]. */
enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

data class PixelArea(val left: Int, val top: Int, val width: Int, val height: Int)

/** The part of a page to keep. Each value is a position from 0 to [SIZE], whatever the size of the image. */
data class Crop(val left: Int = 0, val top: Int = 0, val right: Int = SIZE, val bottom: Int = SIZE) {
    init {
        require(left >= 0 && top >= 0 && right <= SIZE && bottom <= SIZE && right - left >= MIN && bottom - top >= MIN)
    }

    val isWhole: Boolean get() = this == Crop()

    /** The same part after the page is turned to the right [turns] quarters. */
    fun turned(turns: Int): Crop {
        var crop = this
        repeat(turns.mod(4)) { crop = Crop(SIZE - crop.bottom, crop.left, SIZE - crop.top, crop.right) }
        return crop
    }

    /** Moves the given [edges] as far as they can go. With all four, the whole area moves and keeps its size. */
    fun dragged(edges: Set<Edge>, dx: Int, dy: Int): Crop {
        if (edges.size == Edge.entries.size) {
            val x = dx.coerceIn(-left, SIZE - right)
            val y = dy.coerceIn(-top, SIZE - bottom)
            return Crop(left + x, top + y, right + x, bottom + y)
        }
        return Crop(
            left = if (Edge.LEFT in edges) (left + dx).coerceIn(0, right - MIN) else left,
            top = if (Edge.TOP in edges) (top + dy).coerceIn(0, bottom - MIN) else top,
            right = if (Edge.RIGHT in edges) (right + dx).coerceIn(left + MIN, SIZE) else right,
            bottom = if (Edge.BOTTOM in edges) (bottom + dy).coerceIn(top + MIN, SIZE) else bottom,
        )
    }

    fun pixels(width: Int, height: Int): PixelArea {
        fun position(value: Int, size: Int) = (value.toLong() * size / SIZE).toInt()
        val x = position(left, width)
        val y = position(top, height)
        return PixelArea(x, y, maxOf(1, position(right, width) - x), maxOf(1, position(bottom, height) - y))
    }

    companion object {
        const val SIZE = 10_000

        /** Smaller parts would be hard to grab again on the screen. */
        const val MIN = 500
    }
}
