package com.lovenote.app.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSignalTest {
    private val call = CallSignal(
        id = "call",
        caller = "caller",
        video = false,
        status = "ringing",
        startedAt = 10_000,
        updatedAt = 10_000,
        offer = null,
        answer = null,
        legacy = false,
    )

    @Test
    fun ringingExpiresAndFreesTheLineAtDeadline() {
        val deadline = call.startedAt + RING_TIMEOUT_MILLIS
        assertTrue(call.isRinging(deadline - 1))
        assertEquals(1L, call.ringRemainingMillis(deadline - 1))
        assertFalse(call.isRinging(deadline))
        assertFalse(call.holdsLine(deadline))
    }

    @Test
    fun acceptedCallHoldsTheLineUntilItsLastRefreshExpires() {
        val active = call.copy(status = "accepted", updatedAt = 200_000)
        val deadline = active.updatedAt + CALL_LEASE_MILLIS
        assertTrue(active.holdsLine(deadline - 1))
        assertFalse(active.isRinging(deadline - 1))
        assertFalse(active.holdsLine(deadline))
    }

    @Test
    fun declinedAndEndedCallsFreeTheLineImmediately() {
        assertFalse(call.copy(status = "declined").holdsLine(call.startedAt))
        assertFalse(call.copy(status = "ended").holdsLine(call.startedAt))
    }
}
