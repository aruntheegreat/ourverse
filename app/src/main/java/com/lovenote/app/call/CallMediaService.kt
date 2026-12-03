package com.lovenote.app.call

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.lovenote.app.notify.Notifier

/** Keeps call media running if the user switches apps or locks the screen. */
class CallMediaService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        val coupleId = intent?.getStringExtra("coupleId")
        if (id == null || coupleId == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val video = intent.getBooleanExtra("video", false)
        val serviceType = when {
            Build.VERSION.SDK_INT < 30 -> 0
            video -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        val result = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, Notifier.ongoingCall(this, coupleId, id, video, null), serviceType)
        }
        if (CallManager.isCurrentCall(coupleId, id)) {
            CallManager.onMediaServiceReady(id, result.exceptionOrNull())
        } else {
            stopSelf(startId)
        }
        if (result.isFailure) stopSelf(startId)
        return START_NOT_STICKY
    }

    companion object {
        const val NOTIFICATION_ID = 10

        fun start(context: Context, coupleId: String, id: String, video: Boolean) {
            ContextCompat.startForegroundService(context, Intent(context, CallMediaService::class.java).apply {
                putExtra("coupleId", coupleId)
                putExtra("id", id)
                putExtra("video", video)
            })
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallMediaService::class.java))
        }
    }
}
