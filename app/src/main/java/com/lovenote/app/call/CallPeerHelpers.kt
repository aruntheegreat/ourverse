package com.lovenote.app.call

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

internal suspend fun PeerConnection.createDescription(offer: Boolean): SessionDescription =
    suspendCancellableCoroutine { continuation ->
        val observer = object : SdpObserverBase() {
            override fun onCreateSuccess(desc: SessionDescription) = continuation.resume(desc)
            override fun onCreateFailure(error: String?) {
                continuation.resumeWithException(IllegalStateException(error))
            }
        }
        if (offer) createOffer(observer, MediaConstraints())
        else createAnswer(observer, MediaConstraints())
    }

internal suspend fun PeerConnection.applyDescription(desc: SessionDescription, remote: Boolean) =
    suspendCancellableCoroutine { continuation ->
        val observer = object : SdpObserverBase() {
            override fun onSetSuccess() = continuation.resume(Unit)
            override fun onSetFailure(error: String?) {
                continuation.resumeWithException(IllegalStateException(error))
            }
        }
        if (remote) setRemoteDescription(observer, desc) else setLocalDescription(observer, desc)
    }

private abstract class SdpObserverBase : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}

internal abstract class PeerObserverBase : PeerConnection.Observer {
    override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
    override fun onIceConnectionReceivingChange(receiving: Boolean) {}
    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
    override fun onRemoveStream(stream: MediaStream?) {}
    override fun onDataChannel(channel: org.webrtc.DataChannel?) {}
    override fun onRenegotiationNeeded() {}
    override fun onAddStream(stream: MediaStream) {}
}
