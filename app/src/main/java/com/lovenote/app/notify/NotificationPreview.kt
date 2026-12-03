package com.lovenote.app.notify

import android.content.Context
import com.lovenote.app.R
import com.lovenote.app.chat.Message

internal fun Message.notificationPreview(context: Context): String = when {
    once -> context.getString(R.string.notification_view_once)
    isPhoto -> context.getString(R.string.notification_photo)
    isVoice -> context.getString(R.string.notification_voice_note)
    else -> body.take(300)
}
