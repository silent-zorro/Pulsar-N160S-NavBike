package com.rahulgorai.navbike

import com.rahulgorai.navbike.phone.VoipCalls
import com.rahulgorai.navbike.phone.VoipCalls.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class VoipCallsTest {
    @Test fun classifiesWhatsAppCallNotifications() {
        assertEquals(Kind.INCOMING, VoipCalls.classify(1, emptyList(), false))
        assertEquals(Kind.ONGOING, VoipCalls.classify(2, listOf("Answer"), true))
        assertEquals(Kind.INCOMING, VoipCalls.classify(0, listOf("Decline", "Answer"), false))
        assertEquals(Kind.ONGOING, VoipCalls.classify(0, listOf("Speaker", "Hang up"), false))
    }
}
