package io.github.rya112.l3150plus.core

import kotlin.math.roundToInt

/** Printer resolution used by every job. */
const val DPI = 360

/** Unprintable border on each side of a sheet, in pixels at [DPI] (about 3 mm). */
const val MARGIN_PX = 42

/** Paper sizes, stored in portrait orientation. */
enum class Paper(val widthMm: Double, val heightMm: Double) {
    A4(210.0, 297.0),
    LETTER(215.9, 279.4),
    LEGAL(215.9, 355.6),
    A5(148.0, 210.0),
    A6(105.0, 148.0),
    PHOTO_10X15(101.6, 152.4);

    val widthPx: Int get() = (widthMm / 25.4 * DPI).roundToInt()
    val heightPx: Int get() = (heightMm / 25.4 * DPI).roundToInt()

    /** Size of the area the printer can reach. */
    val printableWidthPx: Int get() = widthPx - 2 * MARGIN_PX
    val printableHeightPx: Int get() = heightPx - 2 * MARGIN_PX
}

/** Media identifiers understood by the printer. */
enum class Media(internal val code: Int) {
    PLAIN(0x00),
    MATTE(0x05),
    PREMIUM_GLOSSY(0x0B),
    PREMIUM_SEMIGLOSS(0x0C),
    ENVELOPE(0x25),
    ULTRA_GLOSSY(0x26),
    PHOTO_GLOSSY(0x34),
}

enum class Quality(internal val code: Int) {
    /** Never seen for plain paper in reference output, so it is treated as experimental. */
    DRAFT(0),
    STANDARD(1),
    HIGH(2),
}

data class PrintSettings(
    val paper: Paper = Paper.A4,
    val media: Media = Media.PLAIN,
    val quality: Quality = Quality.STANDARD,
    val grayscale: Boolean = false,
    /**
     * Prints in one head direction only: slower, with better vertical alignment.
     */
    val slow: Boolean = false,
    /** Applied by the printer. Zero changes nothing, and -50 to 50 was seen working on paper. */
    val brightness: Int = 0,
    val contrast: Int = 0,
) {
    val isAdjusted: Boolean get() = brightness != 0 || contrast != 0

    init {
        require(brightness in TONE_RANGE && contrast in TONE_RANGE)
    }

    companion object {
        /** What fits in the command, which has one signed byte for each value. */
        val TONE_RANGE = -128..127
    }
}
