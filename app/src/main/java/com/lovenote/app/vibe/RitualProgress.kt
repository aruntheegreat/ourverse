package com.lovenote.app.vibe

import java.time.Instant
import java.time.ZoneOffset

internal data class RitualProgress(val streak: Int, val longestStreak: Int)

/** A shared UTC day keeps partners in different time zones on the same streak. */
internal fun nextRitualProgress(
    lastCompletedAtMillis: Long?,
    streak: Int,
    longestStreak: Int,
    nowMillis: Long,
): RitualProgress? {
    val today = Instant.ofEpochMilli(nowMillis).atOffset(ZoneOffset.UTC).toLocalDate()
    val previous = lastCompletedAtMillis?.let {
        Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()
    }
    if (previous != null && !previous.isBefore(today)) return null
    val next = if (previous == today.minusDays(1)) streak.coerceAtLeast(0) + 1 else 1
    return RitualProgress(next, maxOf(next, longestStreak))
}
