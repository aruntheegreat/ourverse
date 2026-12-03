package com.lovenote.app.vibe

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RitualProgressTest {
    private fun millis(time: String) = Instant.parse(time).toEpochMilli()

    @Test fun `first completion starts a streak`() {
        assertEquals(RitualProgress(1, 1), nextRitualProgress(null, 0, 0, millis("2026-12-03T12:00:00Z")))
    }

    @Test fun `same shared day cannot count twice`() {
        assertNull(nextRitualProgress(millis("2026-12-03T00:01:00Z"), 5, 7, millis("2026-12-03T23:59:00Z")))
    }

    @Test fun `UTC midnight continues and updates the longest streak`() {
        assertEquals(RitualProgress(6, 6), nextRitualProgress(
            millis("2026-12-02T23:59:00Z"), 5, 5, millis("2026-12-03T00:01:00Z"),
        ))
    }

    @Test fun `missed day resets current streak and keeps the personal best`() {
        assertEquals(RitualProgress(1, 8), nextRitualProgress(
            millis("2026-12-01T23:59:00Z"), 5, 8, millis("2026-12-03T00:01:00Z"),
        ))
    }

    @Test fun `clock moving backwards cannot add a completion`() {
        assertNull(nextRitualProgress(millis("2026-12-04T00:01:00Z"), 5, 8, millis("2026-12-03T12:00:00Z")))
    }
}
