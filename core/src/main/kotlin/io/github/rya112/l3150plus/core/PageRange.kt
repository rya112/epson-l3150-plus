package io.github.rya112.l3150plus.core

/** Parses selections such as "1-3, 7, 10-" into zero-based page indexes. */
object PageRange {
    /** Returns null when [text] is invalid. Blank text selects every page. A dot counts as a comma. */
    fun parse(text: String, pageCount: Int): List<Int>? {
        if (text.isBlank()) return (0 until pageCount).toList()
        val result = mutableListOf<Int>()
        for (part in text.split(',', ';', '.').map { it.trim() }) {
            val match = PART.matchEntire(part) ?: return null
            val (first, dash, last) = match.destructured
            val from = if (first.isEmpty()) 1 else first.toIntOrNull() ?: return null
            val to = when {
                dash.isEmpty() -> from
                last.isEmpty() -> pageCount
                else -> last.toIntOrNull() ?: return null
            }
            if (first.isEmpty() && last.isEmpty()) return null
            if (from < 1 || to > pageCount || from > to) return null
            result += (from - 1)..(to - 1)
        }
        return result
    }

    private val PART = Regex("""(\d*)\s*(-?)\s*(\d*)""")
}
