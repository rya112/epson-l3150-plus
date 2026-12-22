package io.github.rya112.l3150plus.core

/** What was observed while looking for the printer on the network. */
data class WifiFindings(
    val phoneOnWifi: Boolean,
    /** The address saved in the app accepted a connection. */
    val savedAnswers: Boolean,
    /** The printer announced itself on the network. */
    val announced: Boolean,
    val announcedAnswers: Boolean,
)

enum class WifiVerdict {
    OK,

    /** The printer works, at an address other than the saved one. */
    FOUND_ELSEWHERE,
    PHONE_OFF_WIFI,

    /** The printer is on the network but refuses jobs, for example because it is busy. */
    NOT_ANSWERING,

    /** Usual cause: new password, new router, or the printer is off. */
    NOT_ON_NETWORK;

    companion object {
        /** A printer that answers settles the matter, even if the phone itself is the hotspot. */
        fun of(findings: WifiFindings): WifiVerdict = when {
            findings.savedAnswers -> OK
            findings.announcedAnswers -> FOUND_ELSEWHERE
            findings.announced -> NOT_ANSWERING
            !findings.phoneOnWifi -> PHONE_OFF_WIFI
            else -> NOT_ON_NETWORK
        }
    }
}
