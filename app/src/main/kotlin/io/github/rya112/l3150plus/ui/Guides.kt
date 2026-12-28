package io.github.rya112.l3150plus.ui

import io.github.rya112.l3150plus.R

/** Parts of the printer's control panel that a step can point at. */
enum class PanelPart { POWER, WIFI, STATUS, STOP, WIFI_LIGHT, DIRECT_LIGHT }

/** What a step shows besides its text. */
enum class StepAction { WIFI_SETTINGS, USB_DETAILS, NOZZLE_PATTERN, NOZZLE_CHECK, HEAD_CLEANING }

class GuideStep(val text: Int, vararg parts: PanelPart, val action: StepAction? = null) {
    val parts: Set<PanelPart> = parts.toSet()
}

/**
 * Step-by-step instructions, based on the L3150 user's guide.
 * @param checksWifi the last step offers to look for the printer on the network.
 */
enum class Guide(val title: Int, val summary: Int, val checksWifi: Boolean, val steps: List<GuideStep>) {
    WPS(
        R.string.guide_wps, R.string.guide_wps_summary, checksWifi = true,
        steps = listOf(
            GuideStep(R.string.wps_1),
            GuideStep(R.string.wps_2),
            GuideStep(R.string.wps_3, PanelPart.WIFI, PanelPart.WIFI_LIGHT, PanelPart.DIRECT_LIGHT),
            GuideStep(R.string.wps_4, PanelPart.WIFI_LIGHT),
        ),
    ),
    NO_WPS(
        R.string.guide_no_wps, R.string.guide_no_wps_summary, checksWifi = true,
        steps = listOf(GuideStep(R.string.no_wps_1), GuideStep(R.string.no_wps_2), GuideStep(R.string.no_wps_3)),
    ),
    DROPS(
        R.string.guide_drops, R.string.guide_drops_summary, checksWifi = true,
        steps = listOf(
            GuideStep(R.string.drops_1, PanelPart.POWER),
            GuideStep(R.string.drops_2),
            GuideStep(R.string.drops_3),
            GuideStep(R.string.drops_4, PanelPart.STATUS),
        ),
    ),
    RESET(
        R.string.guide_reset, R.string.guide_reset_summary, checksWifi = false,
        steps = listOf(
            GuideStep(R.string.reset_1, PanelPart.POWER),
            GuideStep(R.string.reset_2, PanelPart.STATUS, PanelPart.POWER, PanelPart.WIFI_LIGHT, PanelPart.DIRECT_LIGHT),
            GuideStep(R.string.reset_3),
        ),
    ),
    DIRECT(
        R.string.guide_direct, R.string.guide_direct_summary, checksWifi = true,
        steps = listOf(
            GuideStep(R.string.direct_1, PanelPart.WIFI, PanelPart.STATUS, PanelPart.WIFI_LIGHT, PanelPart.DIRECT_LIGHT),
            GuideStep(R.string.direct_2, PanelPart.STATUS),
            GuideStep(R.string.direct_3, action = StepAction.WIFI_SETTINGS),
        ),
    ),
    USB(
        R.string.guide_usb, R.string.guide_usb_summary, checksWifi = false,
        steps = listOf(
            GuideStep(R.string.usb_1, PanelPart.POWER),
            GuideStep(R.string.usb_2),
            GuideStep(R.string.usb_3),
            GuideStep(R.string.usb_4, action = StepAction.USB_DETAILS),
        ),
    ),
    TWO_SIDED(
        R.string.guide_two_sided, R.string.guide_two_sided_summary, checksWifi = false,
        steps = listOf(GuideStep(R.string.two_sided_1), GuideStep(R.string.two_sided_2), GuideStep(R.string.two_sided_3)),
    ),
    NOZZLES(
        R.string.guide_nozzles, R.string.guide_nozzles_summary, checksWifi = false,
        steps = listOf(
            GuideStep(R.string.nozzles_1),
            GuideStep(R.string.nozzles_2, action = StepAction.NOZZLE_CHECK),
            GuideStep(R.string.nozzles_3, PanelPart.STOP, PanelPart.POWER),
            GuideStep(R.string.nozzles_4, action = StepAction.NOZZLE_PATTERN),
        ),
    ),
    CLEANING(
        R.string.guide_cleaning, R.string.guide_cleaning_summary, checksWifi = false,
        steps = listOf(
            GuideStep(R.string.cleaning_1),
            GuideStep(R.string.cleaning_2, PanelPart.STOP, action = StepAction.HEAD_CLEANING),
            GuideStep(R.string.cleaning_3, PanelPart.POWER),
            GuideStep(R.string.cleaning_4, action = StepAction.NOZZLE_CHECK),
            GuideStep(R.string.cleaning_5),
        ),
    ),
    ALIGNMENT(
        R.string.guide_alignment, R.string.guide_alignment_summary, checksWifi = false,
        steps = listOf(GuideStep(R.string.alignment_1), GuideStep(R.string.alignment_2), GuideStep(R.string.alignment_3)),
    ),
    INK(
        R.string.guide_ink, R.string.guide_ink_summary, checksWifi = false,
        steps = listOf(GuideStep(R.string.ink_1), GuideStep(R.string.ink_2)),
    ),
}

/** Codes of the network connection report, grouped as in the user's guide. */
enum class ReportCode(val label: String, val advice: Int) {
    E1("E-1", R.string.code_1),
    E237("E-2, E-3, E-7", R.string.code_2),
    E5("E-5", R.string.code_5),
    E6("E-6", R.string.code_6),
    E8("E-8", R.string.code_8),
    E9_13("E-9 \u2013 E-13", R.string.code_9),
}
