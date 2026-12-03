package com.lovenote.app.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.lovenote.app.R

internal object Notifier {
    private const val CHANNEL_MESSAGES = "messages"
    private const val CHANNEL_NOTES = "notes"
    private const val CHANNEL_CALLS = "calls"
    private const val CHANNEL_ONGOING_CALLS = "ongoing_calls"
    private const val CHANNEL_PINGS = "pings"
    private const val CHANNEL_STORIES = "stories"
    private const val CHANNEL_CAPSULES = "capsules"
    private const val MESSAGE_ID = 1
    private const val CALL_ID = 5
    private const val PING_ID = 6
    private const val CAPSULE_ID = 7
    private const val STORY_ID = 8
    private val accent = Color.rgb(131, 72, 123)
    private var ringingId: String? = null

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(listOf(
            NotificationChannel(CHANNEL_MESSAGES, context.getString(R.string.notification_channel_messages), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_NOTES, context.getString(R.string.notification_channel_notes), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_PINGS, context.getString(R.string.notification_channel_pings), NotificationManager.IMPORTANCE_HIGH)
                .apply { vibrationPattern = longArrayOf(0, 100) },
            NotificationChannel(CHANNEL_STORIES, context.getString(R.string.notification_channel_stories), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHANNEL_CAPSULES, context.getString(R.string.notification_channel_capsules), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHANNEL_ONGOING_CALLS, context.getString(R.string.notification_channel_ongoing_calls), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CHANNEL_CALLS, context.getString(R.string.notification_channel_calls), NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    vibrationPattern = longArrayOf(0, 600, 400, 600, 400, 600)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build(),
                    )
                },
        ))
    }

    fun notifyIncomingCall(
        context: Context,
        coupleId: String,
        id: String,
        callerName: String,
        video: Boolean,
        remainingMillis: Long,
    ) {
        if (remainingMillis <= 0 || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val open = NotificationRoute(NotificationRoute.CALL, coupleId, id).open(context, 20)
        val answer = NotificationRoute(NotificationRoute.ANSWER, coupleId, id).open(context, 21)
        val decline = CallActionReceiver.action(context, CallActionReceiver.DECLINE, coupleId, id)
        val type = context.getString(if (video) R.string.call_status_incoming_video else R.string.call_status_incoming_voice)
        val notification = base(context, CHANNEL_CALLS)
            .setSmallIcon(if (video) R.drawable.ic_videocam else R.drawable.ic_call)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentTitle(callerName)
            .setContentText(type)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setTimeoutAfter(remainingMillis)
            .setPublicVersion(base(context, CHANNEL_CALLS).setContentTitle(type).build())
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    Person.Builder().setName(callerName).build(), decline, answer,
                ).setIsVideo(video),
            )
        if (!AppVisibility.appVisible && (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())) {
            notification.setFullScreenIntent(open, true)
        }
        if (ringingId != id) manager.cancel(CALL_ID)
        ringingId = id
        manager.notify(CALL_ID, notification.build().apply {
            flags = flags or Notification.FLAG_INSISTENT
        })
    }

    fun cancelIncomingCall(context: Context, id: String? = null) {
        if (id != null && id != ringingId) return
        ringingId = null
        context.getSystemService(NotificationManager::class.java).cancel(CALL_ID)
    }

    fun ongoingCall(context: Context, coupleId: String, id: String, video: Boolean, connectedAt: Long?): Notification {
        val type = context.getString(if (video) R.string.notification_ongoing_video else R.string.notification_ongoing_voice)
        return base(context, CHANNEL_ONGOING_CALLS)
            .setSmallIcon(if (video) R.drawable.ic_videocam else R.drawable.ic_call)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentTitle(type)
            .setContentIntent(NotificationRoute(NotificationRoute.CALL, coupleId, id).open(context, 22))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(connectedAt != null)
            .setUsesChronometer(connectedAt != null)
            .setWhen(connectedAt ?: 0L)
            .addAction(
                R.drawable.ic_call_end, context.getString(R.string.call_end),
                CallActionReceiver.action(context, CallActionReceiver.END, coupleId, id),
            )
            .build()
    }

    fun notifyMessage(context: Context, coupleId: String, sender: String, preview: String, sentAt: Long) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val tag = "chat:$coupleId"
        val participant = Person.Builder().setName(sender).setKey(coupleId).build()
        val previous = manager.activeNotifications.firstOrNull { it.id == MESSAGE_ID && it.tag == tag }
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.app_name)).build())
        val history = previous?.notification?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
        history?.messages?.takeLast(5)?.forEach { style.addMessage(it) }
        style.addMessage(preview, sentAt, participant)
        manager.notify(tag, MESSAGE_ID, base(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle(sender)
            .setContentText(preview)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setWhen(sentAt)
            .setAutoCancel(true)
            .setContentIntent(NotificationRoute(NotificationRoute.CHAT, coupleId).open(context, MESSAGE_ID))
            .setPublicVersion(base(context, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notification_message)
                .setContentTitle(context.getString(R.string.notification_new_message))
                .build())
            .setStyle(style)
            .build())
    }

    fun cancelMessages(context: Context, coupleId: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel("chat:$coupleId", MESSAGE_ID)
        manager.cancel(MESSAGE_ID)
    }

    fun notifyMusic(context: Context, coupleId: String, title: String) =
        notify(context, CHANNEL_PINGS, 9, R.string.music_invite, title, NotificationRoute(NotificationRoute.MUSIC, coupleId))

    fun notifyPing(context: Context, coupleId: String, label: String) =
        notify(context, CHANNEL_PINGS, PING_ID, R.string.notification_ping_title, label, NotificationRoute(NotificationRoute.PING, coupleId))

    fun notifyTimeCapsuleReady(context: Context, coupleId: String, title: String) =
        notify(context, CHANNEL_CAPSULES, CAPSULE_ID, R.string.notification_capsule_title, title, NotificationRoute(NotificationRoute.US, coupleId))

    fun notifyNewStory(context: Context, coupleId: String, sender: String) =
        notify(context, CHANNEL_STORIES, STORY_ID, R.string.notification_story_title, sender, NotificationRoute(NotificationRoute.STORY, coupleId))

    private fun notify(context: Context, channel: String, id: Int, title: Int, body: String, route: NotificationRoute) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val notification = base(context, channel)
            .setContentTitle(context.getString(title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPublicVersion(base(context, channel).setContentTitle(context.getString(title)).build())
            .setContentIntent(route.open(context, id))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    private fun base(context: Context, channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_heart)
        .setColor(accent)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
}

/** Whether the app/chat is currently on screen (no notification needed then). */
object AppVisibility {
    @Volatile var appVisible = false
    @Volatile var chatVisible = false
}

/** Tracks the newest message/note we've already notified (or shown), in prefs. */
object NotifyState {
    private fun prefs(context: Context) =
        context.getSharedPreferences("notify_state", Context.MODE_PRIVATE)

    fun lastMessageMillis(context: Context) = prefs(context).getLong("msg", 0L)
    fun lastNoteMillis(context: Context) = prefs(context).getLong("note", 0L)
    fun lastPingMillis(context: Context) = prefs(context).getLong("ping", 0L)
    fun lastStoryMillis(context: Context) = prefs(context).getLong("story", 0L)

    fun setLastMessage(context: Context, millis: Long) {
        if (millis > lastMessageMillis(context)) {
            prefs(context).edit().putLong("msg", millis).apply()
        }
    }

    fun setLastNote(context: Context, millis: Long) {
        if (millis > lastNoteMillis(context)) {
            prefs(context).edit().putLong("note", millis).apply()
        }
    }

    fun setLastPing(context: Context, millis: Long) {
        if (millis > lastPingMillis(context)) {
            prefs(context).edit().putLong("ping", millis).apply()
        }
    }

    fun setLastStory(context: Context, millis: Long) {
        if (millis > lastStoryMillis(context)) {
            prefs(context).edit().putLong("story", millis).apply()
        }
    }
}
