package com.lovenote.app.call

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.ToneGenerator
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.lovenote.app.R
import com.lovenote.app.notify.Notifier
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/** Owns a single call. Signaling and UI state are serialized on the main thread. */
object CallManager {
    sealed interface State {
        data object Idle : State
        data class Outgoing(val video: Boolean, val ringing: Boolean) : State
        data class Incoming(val video: Boolean, val id: String) : State
        data class Connecting(val video: Boolean) : State
        data class Active(val video: Boolean) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    var localVideoTrack by mutableStateOf<VideoTrack?>(null)
        private set
    var remoteVideoTrack by mutableStateOf<VideoTrack?>(null)
        private set
    var muted by mutableStateOf(false)
        private set
    var speakerOn by mutableStateOf(false)
        private set
    var cameraOn by mutableStateOf(false)
        private set
    var screenSharing by mutableStateOf(false)
        private set
    var frontCamera by mutableStateOf(true)
        private set
    var connectedAtMillis by mutableStateOf<Long?>(null)
        private set

    val eglBase: EglBase by lazy { EglBase.create() }

    private class Session(
        val doc: DocumentReference,
        val id: String,
        val video: Boolean,
        val outgoing: Boolean,
        val legacy: Boolean = false,
    ) {
        val job = Job()
        val mediaReady = CompletableDeferred<Unit>()
        val coupleId: String get() = requireNotNull(doc.parent.parent).id
        val localCandidates = mutableListOf<IceCandidate>()
        val candidateDocs = mutableListOf<DocumentReference>()
        var peer: PeerConnection? = null
        var candidateListener: ListenerRegistration? = null
        var timeout: Job? = null
        var reconnectTimeout: Job? = null
        var published = !outgoing
        var observed = !outgoing
        var requestedMedia = false
        var answerReceived = false
        var negotiated = false
        var iceConnected = false
    }

    private val scope = CoroutineScope(Dispatchers.Main)
    private val db get() = FirebaseFirestore.getInstance()
    private var watch: ListenerRegistration? = null
    private var currentDoc: DocumentReference? = null
    private var myUid: String? = null
    private var session: Session? = null
    private var appContext: Context? = null
    private var ringback: ToneGenerator? = null
    private var ringbackJob: Job? = null

    private fun markRinging(video: Boolean) {
        if ((state as? State.Outgoing)?.ringing == true) return
        state = State.Outgoing(video, ringing = true)
        ringback = runCatching {
            ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70)
        }.getOrNull()?.also { tone ->
            ringbackJob?.cancel()
            ringbackJob = scope.launch {
                while (session?.outgoing == true && (state as? State.Outgoing)?.ringing == true) {
                    tone.startTone(ToneGenerator.TONE_SUP_RINGTONE)
                    delay(2_000)
                    tone.stopTone()
                    delay(4_000)
                }
            }
        }
    }

    private fun stopRingback() {
        ringbackJob?.cancel()
        ringbackJob = null
        ringback?.stopTone()
        ringback?.release()
        ringback = null
    }

    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var previousAudioMode: Int? = null
    private var previousSpeaker: Boolean? = null
    private var camera: CameraVideoCapturer? = null
    private var videoSource: VideoSource? = null
    private var cameraHelper: SurfaceTextureHelper? = null
    private var cameraTrack: VideoTrack? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var screenSource: VideoSource? = null
    private var screenTrack: VideoTrack? = null
    private var screenHelper: SurfaceTextureHelper? = null
    private var pendingProjection: Intent? = null
    private var projectionRequested = false

    private val audio get() = appContext?.getSystemService(AudioManager::class.java)
    private val cameraEnumerator get() = Camera2Enumerator(requireNotNull(appContext))

    fun watch(context: Context, couple: String, uid: String) {
        appContext = context.applicationContext
        val doc = db.collection("couples").document(couple).collection("call").document("current")
        if (currentDoc == doc && myUid == uid) return
        stopWatching()
        currentDoc = doc
        myUid = uid
        watch = doc.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (currentDoc != doc || myUid != uid) return@addSnapshotListener
            if (error != null) {
                session?.let { finish(it, message = R.string.call_error_connection) }
                return@addSnapshotListener
            }
            if (snapshot == null || snapshot.metadata.hasPendingWrites() || snapshot.metadata.isFromCache) return@addSnapshotListener
            val signal = snapshot.toCallSignal()
            val current = session
            when {
                current == null && signal?.isRinging() == true && signal.caller != uid ->
                    showIncoming(doc, signal)
                current != null && signal?.id == current.id -> {
                    current.observed = true
                    observeSignal(current, signal)
                }
                current != null && current.observed -> {
                    finish(current, status = null)
                    if (signal?.isRinging() == true && signal.caller != uid) showIncoming(doc, signal)
                }
            }
        }
    }

    private fun showIncoming(doc: DocumentReference, signal: CallSignal) {
        val incoming = Session(doc, signal.id, signal.video, false, signal.legacy)
        session = incoming
        state = State.Incoming(signal.video, signal.id)
        appContext?.let { context ->
            Notifier.notifyIncomingCall(context, incoming.coupleId, signal.id,
                context.getString(R.string.default_name_partner), signal.video, signal.ringRemainingMillis())
        }
        setTimeout(incoming, signal.ringRemainingMillis()) { finish(incoming, status = null) }
    }

    fun stopWatching() {
        watch?.remove()
        watch = null
        currentDoc = null
        myUid = null
        hangup()
        notice = null
    }

    fun clearNotice() {
        notice = null
    }

    private fun observeSignal(current: Session, signal: CallSignal) {
        when (signal.status) {
            "accepted" -> {
                if (!current.outgoing || current.answerReceived || signal.answer == null) return
                current.answerReceived = true
                stopRingback()
                state = State.Connecting(current.video)
                setTimeout(current, CONNECTION_TIMEOUT_MILLIS) { fail(current) }
                runCall(current) {
                    requireNotNull(current.peer).applyDescription(
                        SessionDescription(SessionDescription.Type.ANSWER, signal.answer),
                        remote = true,
                    )
                    listenForCandidates(current)
                    current.negotiated = true
                    activateIfConnected(current)
                }
            }
            "declined" -> finish(current, status = null, message = R.string.call_declined_notice.takeIf { current.outgoing })
            "ended" -> finish(current, status = null)
            "ringing" -> if (current.outgoing && state is State.Outgoing) {
                markRinging(current.video)
            }
        }
    }

    fun startCall(context: Context, video: Boolean) {
        if (session != null) return
        val doc = currentDoc ?: return
        val uid = myUid ?: return
        val current = Session(doc, UUID.randomUUID().toString(), video, outgoing = true)
        session = current
        state = State.Outgoing(video, ringing = false)
        setTimeout(current, CONNECTION_TIMEOUT_MILLIS) { fail(current) }
        runCall(current) {
            startMediaService(context, current)
            val peer = createPeer(context, current)
            val offer = peer.createDescription(offer = true)
            peer.applyDescription(offer, remote = false)
            val publish = db.runTransaction { transaction ->
                val conflict = transaction.get(doc).toCallSignal()?.takeIf { it.holdsLine() }
                if (conflict == null) {
                    transaction.set(doc, mapOf(
                        "callId" to current.id,
                        "status" to "ringing",
                        "caller" to uid,
                        "video" to video,
                        "offerSdp" to offer.description,
                        "startedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ))
                }
                conflict
            }
            publish.addOnSuccessListener { conflict ->
                if (conflict == null && session !== current) updateSignal(current, "ended")
            }
            val conflict = publish.await()
            if (conflict != null) {
                val incoming = conflict.isRinging() && conflict.caller != uid
                finish(current, status = null, message = R.string.call_busy_notice.takeUnless { incoming })
                if (incoming) showIncoming(doc, conflict)
                return@runCall
            }
            current.published = true
            current.localCandidates.forEach { publishCandidate(current, it) }
            current.localCandidates.clear()
            if (!current.answerReceived) {
                markRinging(video)
                setTimeout(current, RING_TIMEOUT_MILLIS) {
                    finish(current, message = R.string.call_no_answer)
                }
            }
        }
    }

    fun accept(context: Context, id: String) {
        val current = session?.takeIf { it.id == id } ?: return
        if (state !is State.Incoming) return
        state = State.Connecting(current.video)
        Notifier.cancelIncomingCall(context, current.id)
        setTimeout(current, CONNECTION_TIMEOUT_MILLIS) { fail(current) }
        runCall(current) {
            startMediaService(context, current)
            val signal = current.doc.get().await().toCallSignal()
            if (signal?.id != id || !signal.isRinging() || signal.offer == null) {
                finish(current, status = null, message = R.string.call_no_longer_available)
                return@runCall
            }
            val peer = createPeer(context, current)
            peer.applyDescription(SessionDescription(SessionDescription.Type.OFFER, signal.offer), remote = true)
            listenForCandidates(current)
            val answer = peer.createDescription(offer = false)
            peer.applyDescription(answer, remote = false)
            val accepted = db.runTransaction { transaction ->
                val latest = transaction.get(current.doc).toCallSignal()
                if (latest?.id != id || !latest.isRinging()) {
                    false
                } else {
                    transaction.update(current.doc, mapOf(
                        "status" to "accepted",
                        "answerSdp" to answer.description,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ))
                    true
                }
            }.await()
            if (accepted) {
                current.negotiated = true
                activateIfConnected(current)
            } else {
                finish(current, status = null, message = R.string.call_no_longer_available)
            }
        }
    }

    fun decline() {
        session?.takeIf { state is State.Incoming }?.let { finish(it, status = "declined") }
    }

    fun hangup() {
        session?.let { finish(it) }
    }

    fun isCurrentCall(coupleId: String, id: String): Boolean =
        session?.let { it.coupleId == coupleId && it.id == id } == true

    fun endFromNotification(coupleId: String, id: String) {
        if (isCurrentCall(coupleId, id)) hangup()
    }

    fun onMediaServiceReady(id: String, error: Throwable?) {
        session?.takeIf { it.id == id }?.mediaReady?.let {
            if (error == null) it.complete(Unit) else it.completeExceptionally(error)
        }
    }

    private suspend fun startMediaService(context: Context, current: Session) {
        current.requestedMedia = true
        CallMediaService.start(context, current.coupleId, current.id, current.video)
        current.mediaReady.await()
    }

    private fun updateSignal(current: Session, status: String) {
        db.runTransaction { transaction ->
            val signal = transaction.get(current.doc).toCallSignal()
            if (signal?.id == current.id && signal.status in listOf("ringing", "accepted")) {
                transaction.update(current.doc, mapOf(
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "offerSdp" to FieldValue.delete(),
                    "answerSdp" to FieldValue.delete(),
                ))
            }
        }.addOnFailureListener { Log.w("CallManager", "Could not close the call signal", it) }
    }

    private fun runCall(current: Session, block: suspend () -> Unit) {
        scope.launch(current.job) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("CallManager", "Call operation failed", error)
                fail(current)
            }
        }
    }

    private fun setTimeout(current: Session, millis: Long, onTimeout: () -> Unit) {
        current.timeout?.cancel()
        current.timeout = scope.launch(current.job) {
            delay(millis)
            onTimeout()
        }
    }

    private fun fail(current: Session) = finish(current, message = R.string.call_error_connection)

    private fun activateIfConnected(current: Session) {
        if (!current.negotiated || !current.iceConnected || state is State.Active) return
        current.timeout?.cancel()
        connectedAtMillis = SystemClock.elapsedRealtime()
        state = State.Active(current.video)
        appContext?.let {
            val manager = it.getSystemService(NotificationManager::class.java)
            manager.notify(
                CallMediaService.NOTIFICATION_ID,
                Notifier.ongoingCall(it, current.coupleId, current.id, current.video, System.currentTimeMillis()),
            )
        }
        if (current.outgoing) refreshLease(current)
    }

    private fun refreshLease(current: Session) {
        scope.launch(current.job) {
            while (true) {
                delay(30_000)
                try {
                    db.runTransaction { transaction ->
                        val signal = transaction.get(current.doc).toCallSignal()
                        if (signal?.id == current.id && signal.status == "accepted") {
                            transaction.update(current.doc, "updatedAt", FieldValue.serverTimestamp())
                        }
                    }.await()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("CallManager", "Could not refresh the call signal", error)
                }
            }
        }
    }

    private fun ensureFactory(context: Context): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions(),
        )
        return PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory().also { factory = it }
    }

    private suspend fun createPeer(context: Context, current: Session): PeerConnection {
        val factory = ensureFactory(context)
        val config = PeerConnection.RTCConfiguration(callIceServers(context)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val peer = requireNotNull(factory.createPeerConnection(config, object : PeerObserverBase() {
            override fun onIceCandidate(candidate: IceCandidate) {
                scope.launch(current.job) {
                    if (current.published) publishCandidate(current, candidate)
                    else current.localCandidates.add(candidate)
                }
            }

            override fun onTrack(transceiver: org.webrtc.RtpTransceiver) {
                val track = transceiver.receiver.track() as? VideoTrack ?: return
                scope.launch(current.job) { remoteVideoTrack = track }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                scope.launch(current.job) {
                    when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> {
                            current.iceConnected = true
                            current.reconnectTimeout?.cancel()
                            current.reconnectTimeout = null
                            activateIfConnected(current)
                        }
                        PeerConnection.PeerConnectionState.DISCONNECTED -> {
                            current.iceConnected = false
                            if (current.reconnectTimeout == null && state is State.Active) {
                                current.reconnectTimeout = scope.launch(current.job) {
                                    delay(CONNECTION_TIMEOUT_MILLIS)
                                    fail(current)
                                }
                            }
                        }
                        PeerConnection.PeerConnectionState.FAILED -> fail(current)
                        else -> Unit
                    }
                }
            }
        }))
        current.peer = peer
        audioSource = factory.createAudioSource(MediaConstraints())
        audioTrack = factory.createAudioTrack("audio0", audioSource).also {
            peer.addTrack(it, listOf("stream0"))
        }
        audio?.let {
            previousAudioMode = it.mode
            @Suppress("DEPRECATION")
            previousSpeaker = it.isSpeakerphoneOn
            it.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeaker(current.video)
        }
        if (current.video) {
            val enumerator = cameraEnumerator
            val name = enumerator.deviceNames.firstOrNull(enumerator::isFrontFacing)
                ?: enumerator.deviceNames.firstOrNull()
            if (name != null) {
                val capturer = enumerator.createCapturer(name, null)
                if (capturer != null) {
                    camera = capturer
                    frontCamera = enumerator.isFrontFacing(name)
                    cameraHelper = SurfaceTextureHelper.create("call-camera", eglBase.eglBaseContext)
                    val source = factory.createVideoSource(false).also { videoSource = it }
                    capturer.initialize(cameraHelper, context.applicationContext, source.capturerObserver)
                    capturer.startCapture(960, 540, 24)
                    cameraTrack = factory.createVideoTrack("video0", source).also {
                        peer.addTrack(it, listOf("stream0"))
                        localVideoTrack = it
                    }
                    cameraOn = true
                }
            }
        }
        return peer
    }

    private fun publishCandidate(current: Session, candidate: IceCandidate) {
        val field = if (current.outgoing) "callerCandidates" else "calleeCandidates"
        val ref = current.doc.collection(field).document()
        current.candidateDocs.add(ref)
        ref.set(mapOf(
            "callId" to current.id,
            "candidate" to candidate.sdp,
            "sdpMid" to candidate.sdpMid,
            "sdpMLineIndex" to candidate.sdpMLineIndex,
        )).addOnFailureListener { Log.w("CallManager", "Could not publish ICE candidate", it) }
    }

    private fun listenForCandidates(current: Session) {
        val field = if (current.outgoing) "calleeCandidates" else "callerCandidates"
        val collection = current.doc.collection(field)
        val query = if (current.legacy) collection else collection.whereEqualTo("callId", current.id)
        current.candidateListener = query.addSnapshotListener { snapshot, error ->
            if (session !== current) return@addSnapshotListener
            if (error != null) {
                fail(current)
                return@addSnapshotListener
            }
            snapshot?.documentChanges?.forEach { change ->
                if (change.type == com.google.firebase.firestore.DocumentChange.Type.ADDED) {
                    val doc = change.document
                    val id = doc.getString("callId")
                    val candidate = doc.getString("candidate")
                    if (candidate != null && (id == current.id || (current.legacy && id == null))) {
                        current.peer?.addIceCandidate(IceCandidate(
                            doc.getString("sdpMid"),
                            (doc.getLong("sdpMLineIndex") ?: 0L).toInt(),
                            candidate,
                        ))
                    }
                }
            }
        }
    }

    fun toggleMute() {
        val track = audioTrack ?: return
        if (track.setEnabled(muted)) muted = !muted
    }

    fun toggleSpeaker() = setSpeaker(!speakerOn)

    @Suppress("DEPRECATION")
    private fun setSpeaker(enabled: Boolean) {
        val audio = audio ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            if (enabled) {
                val speaker = audio.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return
                if (!audio.setCommunicationDevice(speaker)) return
            } else {
                audio.clearCommunicationDevice()
            }
        } else {
            audio.isSpeakerphoneOn = enabled
        }
        speakerOn = enabled
    }

    fun toggleCamera() {
        val camera = camera ?: return
        if (screenSharing) return
        cameraOn = !cameraOn
        if (cameraOn) camera.startCapture(960, 540, 24) else runCatching { camera.stopCapture() }
        cameraTrack?.setEnabled(cameraOn)
        localVideoTrack = cameraTrack.takeIf { cameraOn }
    }

    fun switchCamera() {
        val current = session ?: return
        val camera = camera ?: return
        if (!cameraOn || screenSharing) return
        val enumerator = cameraEnumerator
        val target = enumerator.deviceNames.firstOrNull {
            if (frontCamera) enumerator.isBackFacing(it) else enumerator.isFrontFacing(it)
        } ?: return
        camera.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFront: Boolean) {
                scope.launch(current.job) { frontCamera = isFront }
            }
            override fun onCameraSwitchError(error: String?) {}
        }, target)
    }

    private fun videoSender() = session?.peer?.senders?.firstOrNull { it.track()?.kind() == "video" }

    fun requestScreenShare(context: Context, projectionData: Intent) {
        if (state !is State.Active || projectionRequested || videoSender() == null) return
        projectionRequested = true
        pendingProjection = projectionData
        runCatching { ScreenShareService.start(context) }.onFailure {
            releaseScreenShare(context)
            notice = R.string.call_share_error
        }
    }

    fun onProjectionServiceReady(context: Context) {
        val data = pendingProjection ?: return
        pendingProjection = null
        val current = session ?: return
        val factory = factory ?: return
        val sender = videoSender() ?: return
        val metrics = context.resources.displayMetrics
        val capturer = ScreenCapturerAndroid(data, object : android.media.projection.MediaProjection.Callback() {
            override fun onStop() {
                scope.launch(current.job) { if (screenSharing) stopScreenShare(context) }
            }
        })
        screenCapturer = capturer
        runCatching {
            screenHelper = SurfaceTextureHelper.create("call-screen", eglBase.eglBaseContext)
            val source = factory.createVideoSource(true).also { screenSource = it }
            capturer.initialize(screenHelper, context, source.capturerObserver)
            capturer.startCapture(metrics.widthPixels / 2, metrics.heightPixels / 2, 15)
            val track = factory.createVideoTrack("screen0", source).also { screenTrack = it }
            check(sender.setTrack(track, false))
            if (cameraOn) runCatching { camera?.stopCapture() }
            localVideoTrack = track
            screenSharing = true
        }.onFailure {
            releaseScreenShare(context)
            notice = R.string.call_share_error
        }
    }

    fun stopScreenShare(context: Context) {
        if (!screenSharing) return
        cameraTrack?.let { videoSender()?.setTrack(it, false) }
        localVideoTrack = cameraTrack.takeIf { cameraOn }
        releaseScreenShare(context)
        if (cameraOn) camera?.startCapture(960, 540, 24)
    }

    private fun releaseScreenShare(context: Context) {
        pendingProjection = null
        screenSharing = false
        runCatching { screenCapturer?.stopCapture() }
        screenCapturer?.dispose()
        screenCapturer = null
        screenTrack?.dispose()
        screenTrack = null
        screenSource?.dispose()
        screenSource = null
        screenHelper?.dispose()
        screenHelper = null
        if (projectionRequested) ScreenShareService.stop(context)
        projectionRequested = false
    }

    private fun finish(current: Session, status: String? = "ended", message: Int? = null) {
        if (session !== current) return
        if (status != null && current.published) updateSignal(current, status)
        stopRingback()
        current.job.cancel()
        current.mediaReady.cancel()
        current.candidateListener?.remove()
        if (current.candidateDocs.isNotEmpty()) {
            val batch = db.batch()
            current.candidateDocs.forEach { batch.delete(it) }
            batch.commit()
        }
        session = null
        state = State.Idle
        localVideoTrack = null
        remoteVideoTrack = null
        appContext?.let {
            if (!current.outgoing) Notifier.cancelIncomingCall(it, current.id)
            releaseScreenShare(it)
            if (current.requestedMedia) CallMediaService.stop(it)
        }
        runCatching { camera?.stopCapture() }
        camera?.dispose()
        camera = null
        current.peer?.dispose()
        cameraTrack?.dispose()
        cameraTrack = null
        videoSource?.dispose()
        videoSource = null
        cameraHelper?.dispose()
        cameraHelper = null
        audioTrack?.dispose()
        audioTrack = null
        audioSource?.dispose()
        audioSource = null
        restoreAudioRoute()
        muted = false
        speakerOn = false
        cameraOn = false
        connectedAtMillis = null
        notice = message
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioRoute() {
        val mode = previousAudioMode ?: return
        audio?.let {
            if (Build.VERSION.SDK_INT >= 31) it.clearCommunicationDevice()
            else previousSpeaker?.let { previous -> it.isSpeakerphoneOn = previous }
            it.mode = mode
        }
        previousAudioMode = null
        previousSpeaker = null
    }
}
