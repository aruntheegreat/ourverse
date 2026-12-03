package com.lovenote.app.call

import com.google.firebase.firestore.DocumentSnapshot

internal const val RING_TIMEOUT_MILLIS = 60_000L
internal const val CONNECTION_TIMEOUT_MILLIS = 30_000L
internal const val CALL_LEASE_MILLIS = 120_000L

internal data class CallSignal(
    val id: String,
    val caller: String,
    val video: Boolean,
    val status: String,
    val startedAt: Long,
    val updatedAt: Long,
    val offer: String?,
    val answer: String?,
    val legacy: Boolean,
) {
    fun ringRemainingMillis(now: Long = System.currentTimeMillis()): Long =
        (startedAt + RING_TIMEOUT_MILLIS - now).coerceIn(0L, RING_TIMEOUT_MILLIS)

    fun isRinging(now: Long = System.currentTimeMillis()): Boolean =
        status == "ringing" && ringRemainingMillis(now) > 0

    fun holdsLine(now: Long = System.currentTimeMillis()): Boolean =
        isRinging(now) || (status == "accepted" && now - updatedAt < CALL_LEASE_MILLIS)
}

internal fun DocumentSnapshot.toCallSignal(): CallSignal? {
    val caller = getString("caller") ?: return null
    val status = getString("status") ?: return null
    val startedAt = getTimestamp("startedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        ?.toDate()?.time ?: return null
    val id = getString("callId")
    return CallSignal(
        id = id ?: "$caller:$startedAt",
        caller = caller,
        video = getBoolean("video") ?: false,
        status = status,
        startedAt = startedAt,
        updatedAt = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: startedAt,
        offer = getString("offerSdp"),
        answer = getString("answerSdp"),
        legacy = id == null,
    )
}
