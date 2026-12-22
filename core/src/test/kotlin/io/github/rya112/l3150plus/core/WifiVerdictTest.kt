package io.github.rya112.l3150plus.core

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class WifiVerdictTest {
    private fun verdict(phone: Boolean, saved: Boolean, announced: Boolean, answers: Boolean) =
        WifiVerdict.of(WifiFindings(phone, saved, announced, answers))

    @Test
    fun eachSituationHasItsVerdict() {
        assertEquals(WifiVerdict.OK, verdict(phone = true, saved = true, announced = false, answers = false))
        assertEquals(WifiVerdict.FOUND_ELSEWHERE, verdict(phone = true, saved = false, announced = true, answers = true))
        assertEquals(WifiVerdict.NOT_ANSWERING, verdict(phone = true, saved = false, announced = true, answers = false))
        assertEquals(WifiVerdict.PHONE_OFF_WIFI, verdict(phone = false, saved = false, announced = false, answers = false))
        assertEquals(WifiVerdict.NOT_ON_NETWORK, verdict(phone = true, saved = false, announced = false, answers = false))
    }

    @Test
    fun aHotspotPhoneCanStillReachThePrinter() {
        assertEquals(WifiVerdict.FOUND_ELSEWHERE, verdict(phone = false, saved = false, announced = true, answers = true))
    }

    @Test
    fun publicAddressesAreNeverProbed() {
        assertFalse(NetworkPrinter.answers(InetAddress.getByName("8.8.8.8")) { error("must not connect") })
    }
}
