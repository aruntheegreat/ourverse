package com.lovenote.app.notify

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lovenote.app.MainActivity

internal data class NotificationRoute(
    val destination: String,
    val coupleId: String? = null,
    val callId: String? = null,
) {
    fun open(context: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (callId != null) {
                data = Uri.Builder().scheme("ourverse").authority(destination)
                    .appendPath(coupleId).appendPath(callId).build()
            }
            putExtra(DESTINATION, destination)
            putExtra(COUPLE_ID, coupleId)
            putExtra(CALL_ID, callId)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHAT = "chat"
        const val STORY = "story"
        const val US = "us"
        const val MUSIC = "music"
        const val PING = "ping"
        const val CALL = "call"
        const val ANSWER = "answer"
        const val DESTINATION = "com.lovenote.app.notification.destination"
        const val COUPLE_ID = "com.lovenote.app.notification.couple"
        const val CALL_ID = "com.lovenote.app.notification.call"

        fun from(intent: Intent): NotificationRoute? {
            val destination = intent.getStringExtra(DESTINATION) ?: return null
            return NotificationRoute(destination, intent.getStringExtra(COUPLE_ID), intent.getStringExtra(CALL_ID))
        }
    }
}
