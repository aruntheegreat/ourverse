package com.lovenote.app.call

import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lovenote.app.R
import com.lovenote.app.notify.NotificationRoute
import com.lovenote.app.ui.Avatar
import com.lovenote.app.ui.Haptic
import com.lovenote.app.ui.giveFeedback
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private val CallSurface = Color(0xFF262033)
private val CallText = Color(0xFFF7F0FC)
private val CallSecondaryText = Color(0xFFD9CBE5)
private val CallAccent = Color(0xFFF4D5EE)
private val AnswerColor = Color(0xFFB9E9CB)
private val EndColor = Color(0xFFFFB2B8)

private fun durationLabel(elapsedMillis: Long): String {
    val total = (elapsedMillis / 1000).coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}

@Composable
internal fun CallOverlay(
    partnerName: String,
    partnerPhoto: String,
    coupleId: String,
    route: NotificationRoute?,
    onRouteHandled: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val state = CallManager.state
    val incoming = state as? CallManager.State.Incoming
    var confirmingEnd by remember(state) { mutableStateOf(false) }
    var requestedCallId by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionError by remember { mutableStateOf<Int?>(null) }

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val id = requestedCallId
        requestedCallId = null
        val ringing = CallManager.state as? CallManager.State.Incoming
        if (ringing != null && ringing.id == id) {
            if (context.hasCallPermissions(ringing.video)) {
                CallManager.accept(context, ringing.id)
            } else {
                view.giveFeedback(Haptic.REJECT)
                permissionError = if (ringing.video) R.string.call_video_permission else R.string.call_audio_permission
            }
        }
    }

    fun answer(call: CallManager.State.Incoming) {
        view.giveFeedback(Haptic.CONFIRM)
        permissionError = null
        if (context.hasCallPermissions(call.video)) {
            CallManager.accept(context, call.id)
        } else if (requestedCallId == null) {
            requestedCallId = call.id
            permissions.launch(callPermissions(call.video))
        }
    }

    LaunchedEffect(route, incoming) {
        if (route?.destination == NotificationRoute.ANSWER && route.coupleId == coupleId &&
            incoming != null && incoming.id == route.callId
        ) {
            onRouteHandled()
            answer(incoming)
        }
    }

    val notice = CallManager.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
            CallManager.clearNotice()
        }
    }
    if (state == CallManager.State.Idle) return

    val isVideo = when (state) {
        is CallManager.State.Outgoing -> state.video
        is CallManager.State.Incoming -> state.video
        is CallManager.State.Connecting -> state.video
        is CallManager.State.Active -> state.video
        CallManager.State.Idle -> false
    }
    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            CallManager.requestScreenShare(context, data)
        }
    }

    val activity = context as? Activity
    DisposableEffect(activity) {
        activity?.showCallOverLockScreen(true)
        onDispose { activity?.showCallOverLockScreen(false) }
    }

    BackHandler { confirmingEnd = true }
    if (confirmingEnd) {
        AlertDialog(
            onDismissRequest = { confirmingEnd = false },
            title = { Text(stringResource(if (incoming != null) R.string.call_decline else R.string.call_end_title)) },
            confirmButton = {
                TextButton(onClick = {
                    view.giveFeedback(Haptic.REJECT)
                    if (incoming != null) CallManager.decline() else CallManager.hangup()
                }) { Text(stringResource(if (incoming != null) R.string.call_decline else R.string.call_end)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingEnd = false }) { Text(stringResource(R.string.call_keep_open)) }
            },
        )
    }

    val remote = CallManager.remoteVideoTrack
    val local = CallManager.localVideoTrack
    val hasRemote = isVideo && remote != null
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(CallSurface).pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        },
    ) {
        val compact = maxHeight < 440.dp
        if (hasRemote) {
            VideoView(track = requireNotNull(remote), modifier = Modifier.fillMaxSize())
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xFF392E49), CallSurface, Color(0xFF171321))),
                ),
            )
        }

        if (hasRemote) {
            Box(Modifier.fillMaxWidth().height(170.dp).background(
                Brush.verticalGradient(listOf(Color(0xAA171321), Color.Transparent)),
            ))
        }

        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .align(if (hasRemote) Alignment.TopCenter else Alignment.Center)
                        .padding(top = if (hasRemote) 12.dp else 0.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!hasRemote) {
                        val avatarSize = if (compact) 48.dp else 106.dp
                        Box(
                            Modifier.border(1.dp, CallAccent.copy(alpha = 0.55f), CircleShape)
                                .padding(if (compact) 4.dp else 8.dp),
                        ) {
                            Avatar(name = partnerName, photoUrl = partnerPhoto, size = avatarSize)
                        }
                        Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
                    }
                    Text(
                        text = partnerName,
                        modifier = Modifier.widthIn(max = if (hasRemote && local != null) 160.dp else 300.dp),
                        color = CallText,
                        style = if (compact || hasRemote) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = callStatus(state),
                        color = CallSecondaryText,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
                if (isVideo && local != null) {
                    val frame = RoundedCornerShape(16.dp)
                    VideoView(
                        track = local,
                        mirror = CallManager.frontCamera && !CallManager.screenSharing,
                        preview = true,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp)
                            .size(width = if (compact) 60.dp else 88.dp, height = if (compact) 82.dp else 126.dp)
                            .border(1.dp, CallAccent.copy(alpha = 0.55f), frame).clip(frame),
                    )
                }
            }

            Column(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                    .padding(bottom = if (compact) 8.dp else 16.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xF1262033))
                    .padding(horizontal = 8.dp, vertical = if (compact) 8.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (incoming != null) {
                    permissionError?.let {
                        Text(
                            stringResource(it),
                            modifier = Modifier.padding(bottom = 12.dp),
                            color = EndColor,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        CallButton(stringResource(R.string.call_decline), painter = painterResource(R.drawable.ic_call_end),
                            color = EndColor, large = !compact, feedback = Haptic.REJECT) { CallManager.decline() }
                        CallButton(
                            stringResource(R.string.call_accept),
                            painter = if (isVideo) painterResource(R.drawable.ic_videocam) else null,
                            icon = Icons.Default.Call,
                            color = AnswerColor,
                            large = !compact,
                            feedback = null,
                        ) { answer(incoming) }
                    }
                } else {
                    if (isVideo && state is CallManager.State.Active) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            CallButton(stringResource(R.string.call_flip),
                                icon = Icons.Default.Refresh,
                                enabled = CallManager.cameraOn && !CallManager.screenSharing,
                            ) { CallManager.switchCamera() }
                            CallButton(
                                stringResource(if (CallManager.screenSharing) R.string.call_share_stop else R.string.call_share),
                                painter = painterResource(R.drawable.ic_screen_share),
                                selected = CallManager.screenSharing,
                            ) {
                                if (CallManager.screenSharing) CallManager.stopScreenShare(context)
                                else projectionLauncher.launch(
                                    context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        if (state !is CallManager.State.Outgoing || state.ringing) {
                            CallButton(
                                stringResource(if (CallManager.muted) R.string.call_unmute else R.string.call_mute),
                                painter = painterResource(if (CallManager.muted) R.drawable.ic_mic_off else R.drawable.ic_mic),
                                selected = CallManager.muted,
                            ) { CallManager.toggleMute() }
                            CallButton(
                                stringResource(R.string.call_speaker),
                                painter = painterResource(if (CallManager.speakerOn) R.drawable.ic_volume_up else R.drawable.ic_volume_mute),
                                selected = CallManager.speakerOn,
                            ) { CallManager.toggleSpeaker() }
                            if (isVideo) {
                                CallButton(
                                    stringResource(if (CallManager.cameraOn) R.string.call_camera_off else R.string.call_camera_on),
                                    painter = painterResource(R.drawable.ic_videocam),
                                    selected = !CallManager.cameraOn,
                                    enabled = !CallManager.screenSharing,
                                ) { CallManager.toggleCamera() }
                            }
                        }
                        CallButton(
                            stringResource(R.string.call_end),
                            painter = painterResource(R.drawable.ic_call_end),
                            color = EndColor,
                            feedback = Haptic.REJECT,
                        ) { CallManager.hangup() }
                    }
                }
            }
        }
    }
}

@Composable
private fun callStatus(state: CallManager.State): String = when (state) {
    is CallManager.State.Outgoing -> stringResource(if (state.ringing) R.string.call_status_ringing else R.string.call_status_calling)
    is CallManager.State.Incoming -> stringResource(if (state.video) R.string.call_status_incoming_video else R.string.call_status_incoming_voice)
    is CallManager.State.Connecting -> stringResource(R.string.call_status_connecting)
    is CallManager.State.Active -> {
        val connectedAt = CallManager.connectedAtMillis ?: SystemClock.elapsedRealtime()
        var now by remember(connectedAt) { mutableStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(connectedAt) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(1_000)
            }
        }
        durationLabel(now - connectedAt)
    }
    CallManager.State.Idle -> ""
}

@Composable
private fun CallButton(
    label: String,
    painter: Painter? = null,
    icon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    color: Color? = null,
    large: Boolean = false,
    feedback: Haptic? = Haptic.TAP,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val background = color ?: if (selected) CallAccent else Color(0xFF42364E)
    val tint = if (color != null || selected) CallSurface else CallText
    Column(
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(
            enabled = enabled,
            role = Role.Button,
            onClick = {
                feedback?.let { view.giveFeedback(it) }
                onClick()
            },
        ).padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(if (large) 64.dp else 48.dp)
                .background(background.copy(alpha = if (enabled) 1f else 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (painter != null) Icon(painter, null, tint = tint, modifier = Modifier.size(24.dp))
            else if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = CallText, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun VideoView(
    track: VideoTrack,
    mirror: Boolean = false,
    preview: Boolean = false,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceViewRenderer(context).apply {
                init(CallManager.eglBase.eglBaseContext, null)
                setScalingType(if (preview) RendererCommon.ScalingType.SCALE_ASPECT_FILL else RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                setEnableHardwareScaler(true)
                if (preview) setZOrderMediaOverlay(true)
            }
        },
        update = { view ->
            view.setMirror(mirror)
            val previous = view.tag as? VideoTrack
            if (previous !== track) {
                runCatching { previous?.removeSink(view) }
                track.addSink(view)
                view.tag = track
            }
        },
        onRelease = { view ->
            runCatching { (view.tag as? VideoTrack)?.removeSink(view) }
            view.release()
        },
    )
}

@Suppress("DEPRECATION")
private fun Activity.showCallOverLockScreen(enabled: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(enabled)
        setTurnScreenOn(enabled)
    } else {
        val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        if (enabled) window.addFlags(flags) else window.clearFlags(flags)
    }
}
