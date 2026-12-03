package com.lovenote.app.notify

import com.lovenote.app.vibe.toListeningInvite
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.lovenote.app.MainActivity
import com.lovenote.app.R
import com.lovenote.app.chat.Message
import com.lovenote.app.call.CallManager
import com.lovenote.app.call.toCallSignal


/**
 * Keeps a live Firestore connection while the app is closed so messages and
 * notes notify instantly (no paid push service needed). Started on app launch
 * and after boot; survives thanks to the battery-optimization exemption.
 */
class ListenerService : Service() {

    private val registrations = mutableListOf<ListenerRegistration>()
    private val coupleRegistrations = mutableListOf<ListenerRegistration>()
    private var coupleId: String? = null
    private var attachedUid: String? = null
    private var partnerRegistration: ListenerRegistration? = null
    private var partnerName: String? = null
    private var partnerUid: String? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(FOREGROUND_ID, buildQuietNotification())
        // Auth restores asynchronously (especially after boot) — attach
        // whenever a user becomes available instead of checking once.
        val listener = FirebaseAuth.AuthStateListener { auth ->
            val uid = auth.currentUser?.uid
            when {
                uid != null && uid != attachedUid -> {
                    detachAll()
                    attachedUid = uid
                    attach(uid)
                }
                uid == null -> {
                    detachAll()
                    attachedUid = null
                    CallManager.stopWatching()
                }
            }
        }
        authListener = listener
        FirebaseAuth.getInstance().addAuthStateListener(listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        authListener?.let { FirebaseAuth.getInstance().removeAuthStateListener(it) }
        detachAll()
        super.onDestroy()
    }

    private fun detachAll() {
        registrations.forEach { it.remove() }
        registrations.clear()
        detachCouple()
        coupleId = null
    }

    private fun detachCouple() {
        coupleRegistrations.forEach { it.remove() }
        coupleRegistrations.clear()
        partnerRegistration?.remove()
        partnerRegistration = null
        partnerName = null
        partnerUid = null
        Notifier.cancelIncomingCall(this)
    }

    private fun attach(uid: String) {
        val db = FirebaseFirestore.getInstance()
        registrations += db.collection("users").document(uid)
            .addSnapshotListener { snap, _ ->
                if (snap == null || attachedUid != uid) return@addSnapshotListener
                val cid = snap.getString("coupleId")
                if (cid != coupleId) {
                    coupleId?.let { CallManager.stopWatching() }
                    detachCouple()
                    coupleId = cid
                    if (cid != null) listenToCouple(db, cid, uid)
                }
            }
    }

    private fun listenToCouple(db: FirebaseFirestore, cid: String, uid: String) {
        val couple = db.collection("couples").document(cid)
        var lastMusicInvite: String? = null
        coupleRegistrations += couple.collection("state").document("listening").addSnapshotListener { snap, _ ->
            val invite = snap?.toListeningInvite() ?: return@addSnapshotListener
            if (invite.id != lastMusicInvite && invite.pending && invite.sender != uid) {
                lastMusicInvite = invite.id
                Notifier.notifyMusic(this, cid, invite.title)
            }
        }
        var alertedCallId: String? = null
        coupleRegistrations += couple.addSnapshotListener { snap, _ ->
            val other = (snap?.get("members") as? List<*>)?.firstOrNull { it is String && it != uid } as? String
            if (other == partnerUid) return@addSnapshotListener
            partnerRegistration?.remove()
            partnerName = null
            partnerUid = other
            partnerRegistration = other?.let { id ->
                db.collection("users").document(id).addSnapshotListener { profile, _ ->
                    if (partnerUid == id) partnerName = profile?.getString("displayName")?.takeIf { it.isNotBlank() }
                }
            }
        }

        coupleRegistrations += couple.collection("call").document("current")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                if (error != null || snap == null || snap.metadata.hasPendingWrites() || snap.metadata.isFromCache) {
                    return@addSnapshotListener
                }
                val signal = snap.toCallSignal()
                if (signal?.isRinging() == true && signal.caller != uid) {
                    if (alertedCallId != signal.id) {
                        alertedCallId = signal.id
                        Notifier.notifyIncomingCall(
                            this, cid, signal.id,
                            partnerName ?: getString(R.string.default_name_partner),
                            signal.video, signal.ringRemainingMillis(),
                        )
                    }
                } else {
                    alertedCallId?.let { Notifier.cancelIncomingCall(this, it) }
                    alertedCallId = null
                }
            }

        coupleRegistrations += db.collection("couples").document(cid).collection("messages")
            .orderBy("sentAt", Query.Direction.DESCENDING).limit(1)
            .addSnapshotListener { snap, _ ->
                val doc = snap?.documents?.firstOrNull() ?: return@addSnapshotListener
                val message = Message.fromMap(doc.id, doc.data ?: emptyMap())
                val millis = message.sentAt?.toDate()?.time ?: return@addSnapshotListener
                if (!message.isMine(uid) && !message.seen && !AppVisibility.appVisible &&
                    millis > NotifyState.lastMessageMillis(this)
                ) {
                    NotifyState.setLastMessage(this, millis)
                    Notifier.notifyMessage(
                        this, cid, partnerName ?: getString(R.string.default_name_partner),
                        message.notificationPreview(this), millis,
                    )
                }
            }

        coupleRegistrations += db.collection("couples").document(cid).collection("pings")
            .orderBy("sentAt", Query.Direction.DESCENDING).limit(1)
            .addSnapshotListener { snap, _ ->
                val doc = snap?.documents?.firstOrNull() ?: return@addSnapshotListener
                val sender = doc.getString("senderUid") ?: return@addSnapshotListener
                if (sender == uid) return@addSnapshotListener
                val opened = doc.getBoolean("opened") ?: false
                val millis = doc.getTimestamp("sentAt")?.toDate()?.time ?: return@addSnapshotListener
                if (!opened && !AppVisibility.appVisible && millis > NotifyState.lastPingMillis(this)) {
                    val typeName = doc.getString("type") ?: "PING"
                    val label = try {
                        com.lovenote.app.us.PingType.valueOf(typeName).label
                    } catch (_: Exception) { "Ping" }
                    NotifyState.setLastPing(this, millis)
                    Notifier.notifyPing(this, cid, label)
                }
            }

        coupleRegistrations += db.collection("couples").document(cid).collection("stories")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(1)
            .addSnapshotListener { snap, _ ->
                val doc = snap?.documents?.firstOrNull() ?: return@addSnapshotListener
                val sender = doc.getString("senderUid") ?: return@addSnapshotListener
                if (sender == uid) return@addSnapshotListener
                val millis = doc.getTimestamp("createdAt")?.toDate()?.time ?: return@addSnapshotListener
                val expires = doc.getTimestamp("expiresAt")?.toDate()?.time ?: (millis + 86_400_000L)
                if (expires < System.currentTimeMillis()) return@addSnapshotListener
                if (!AppVisibility.appVisible && millis > NotifyState.lastStoryMillis(this)) {
                    NotifyState.setLastStory(this, millis)
                    Notifier.notifyNewStory(this, cid, partnerName ?: getString(R.string.default_name_partner))
                }
            }
    }

    private fun buildQuietNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                "Background connection",
                NotificationManager.IMPORTANCE_MIN,
            ).apply { description = "Keeps OurVerse connected for instant notifications" },
        )
        val open = PendingIntent.getActivity(
            this,
            30,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_heart)
            .setContentTitle(getString(R.string.notification_background_title))
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private const val FOREGROUND_ID = 3
        private const val CHANNEL = "background"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ListenerService::class.java),
                )
            }
        }
    }
}
