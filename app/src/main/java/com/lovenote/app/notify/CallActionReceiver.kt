package com.lovenote.app.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.lovenote.app.call.CallManager
import com.lovenote.app.call.toCallSignal

internal class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val coupleId = intent.getStringExtra(NotificationRoute.COUPLE_ID) ?: return
        val id = intent.getStringExtra(NotificationRoute.CALL_ID) ?: return
        if (intent.action == END) {
            CallManager.endFromNotification(coupleId, id)
            return
        }
        if (intent.action != DECLINE) return

        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val db = FirebaseFirestore.getInstance()
        val doc = db.collection("couples").document(coupleId).collection("call").document("current")
        val result = goAsync()
        db.runTransaction { transaction ->
            val signal = transaction.get(doc).toCallSignal()
            if (signal?.id == id && signal.caller != uid && signal.isRinging()) {
                transaction.update(doc, mapOf(
                    "status" to "declined",
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "offerSdp" to FieldValue.delete(),
                    "answerSdp" to FieldValue.delete(),
                ))
                true
            } else {
                false
            }
        }.addOnCompleteListener { task ->
            if (task.isSuccessful && task.result) Notifier.cancelIncomingCall(context, id)
            task.exception?.let { Log.w("CallActionReceiver", "Could not decline call", it) }
            result.finish()
        }
    }

    companion object {
        const val DECLINE = "com.lovenote.app.call.DECLINE"
        const val END = "com.lovenote.app.call.END"

        fun action(context: Context, action: String, coupleId: String, id: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, CallActionReceiver::class.java).apply {
                    this.action = action
                    data = Uri.Builder().scheme("ourverse").authority("call").appendPath(coupleId).appendPath(id).build()
                    putExtra(NotificationRoute.COUPLE_ID, coupleId)
                    putExtra(NotificationRoute.CALL_ID, id)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
