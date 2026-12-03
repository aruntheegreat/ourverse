package com.lovenote.app.chat

import android.Manifest
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import com.lovenote.app.R
import com.lovenote.app.call.CallManager
import com.lovenote.app.notify.AppVisibility
import com.lovenote.app.call.callPermissions
import com.lovenote.app.call.hasCallPermissions
import com.lovenote.app.ui.Haptic
import com.lovenote.app.ui.giveFeedback
import com.lovenote.app.settings.AppSettings
import com.lovenote.app.ui.Avatar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


private const val TYPING_VISIBLE_MILLIS = 6_000L
private const val TYPING_HEARTBEAT_MILLIS = 2_000L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    onSettingsClick: () -> Unit,
) {
    val repository = vm.repository
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val sending by vm.sending.collectAsStateWithLifecycle()
    val sendFailed by vm.sendFailed.collectAsStateWithLifecycle()
    LaunchedEffect(sendFailed) {
        if (sendFailed) {
            snackbar.showSnackbar(context.getString(R.string.chat_draft_send_failed))
            vm.clearSendError()
        }
    }
    // null = still loading (so the empty state doesn't flash on entry)
    val messagesOrNull by remember(repository) {
        repository.resetPagination()
        repository.messages()
    }.collectAsStateWithLifecycle(initialValue = null)
    val messages = messagesOrNull.orEmpty()
    val listState = rememberLazyListState()
    var olderMessages by remember { mutableStateOf<List<Message>>(emptyList()) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }

    // Follow new arrivals only when already near the newest messages.
    // Reading older history should not jump back to the bottom.
    LaunchedEffect(messages.firstOrNull()?.id) {
        if (messages.isNotEmpty() && listState.firstVisibleItemIndex <= 1) {
            listState.animateScrollToItem(0)
        }
    }

    // Combined list: newest first (real-time) + older (paginated, appended at tail).
    val messageIds = remember(messages) { messages.map { it.id }.toSet() }
    val allMessages = remember(messages, olderMessages) {
        messages + olderMessages.filter { it.id !in messageIds }
    }
    val currentMessages by rememberUpdatedState(allMessages)

    // Load older messages when the user scrolls to the oldest end (top in reversed layout).
    LaunchedEffect(listState) {
        snapshotFlow {
            // Largest index is the oldest visible message in the reversed list.
            val topIndex = listState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: 0
            val totalItems = listState.layoutInfo.totalItemsCount
            topIndex to totalItems
        }.collect { (topIndex, totalItems) ->
            if (topIndex >= totalItems - 3 && !loadingMore && hasMore && currentMessages.isNotEmpty()) {
                loadingMore = true
                try {
                    val loaded = repository.loadOlderMessages()
                    olderMessages = (olderMessages + loaded).distinctBy { it.id }
                    hasMore = repository.canLoadMore()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    snackbar.showSnackbar(context.getString(R.string.chat_history_failed))
                } finally {
                    loadingMore = false
                }
            }
        }
    }

    val partnerTypingAt by remember(repository) { repository.partnerTypingAt() }.collectAsStateWithLifecycle(initialValue = null)
    // Re-evaluate "Active …m ago" periodically even when nothing recomposes.
    var presenceNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            presenceNow = System.currentTimeMillis()
        }
    }
    val anniversary by remember(repository) { repository.anniversaryMillis() }.collectAsStateWithLifecycle(initialValue = null)
    val partner by remember(repository) { repository.partnerProfile() }.collectAsStateWithLifecycle(initialValue = null)
    var viewingPhoto by remember { mutableStateOf<Message?>(null) }
    val input by vm.input.collectAsStateWithLifecycle()
    var reactingTo by remember { mutableStateOf<String?>(null) }
    val editing by vm.editing.collectAsStateWithLifecycle()
    val replying by vm.replying.collectAsStateWithLifecycle()
    var hiddenIds by remember { mutableStateOf(HiddenMessages.load(context)) }
    val visibleMessages = allMessages.filter { it.id !in hiddenIds }
    val clipboard = LocalClipboardManager.current
    var lastHeartbeat by remember { mutableStateOf(0L) }

    // Read receipts: stamp partner messages as seen while the chat is open.
    LaunchedEffect(messages) {
        runCatching { repository.markPartnerMessagesSeen(messages) }
    }

    DisposableEffect(Unit) {
        AppVisibility.chatVisible = true
        onDispose {
            AppVisibility.chatVisible = false
            VoicePlayer.stop()
        }
    }

    // Typing indicator visibility with expiry.
    var partnerTyping by remember { mutableStateOf(false) }
    LaunchedEffect(partnerTypingAt) {
        val at = partnerTypingAt
        val remaining = if (at == null) 0 else at + TYPING_VISIBLE_MILLIS - System.currentTimeMillis()
        if (remaining > 0) {
            partnerTyping = true
            delay(remaining)
        }
        partnerTyping = false
    }

    val pendingPhoto by vm.pendingPhoto.collectAsStateWithLifecycle()
    val pendingOnce by vm.pendingOnce.collectAsStateWithLifecycle()
    var recording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableStateOf(0) }
    var playingVoiceId by remember { mutableStateOf<String?>(null) }
    val recorder = remember { VoiceRecorder(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(recorder, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                recorder.cancel()
                recording = false
                VoicePlayer.stop()
                playingVoiceId = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            recorder.cancel()
        }
    }
    val sendingPhoto by vm.sendingPhoto.collectAsStateWithLifecycle()
    val pendingVoice by vm.pendingVoice.collectAsStateWithLifecycle()
    val sendingVoice by vm.sendingVoice.collectAsStateWithLifecycle()

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val encoded = runCatching { PhotoEncoder.encode(context, uri) }.getOrNull()
                if (encoded != null) vm.setPendingPhoto(encoded)
                else snackbar.showSnackbar(context.getString(R.string.chat_photo_failed))
            }
        }
    }

    var cameraTarget by rememberSaveable { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved ->
        val uri = cameraTarget
        cameraTarget = null
        if (uri != null) {
            scope.launch {
                try {
                    if (saved) {
                        val encoded = runCatching { PhotoEncoder.encode(context, uri) }.getOrNull()
                        if (encoded != null) vm.setPendingPhoto(encoded)
                        else snackbar.showSnackbar(context.getString(R.string.chat_photo_failed))
                    }
                } finally {
                    // This URI was created by launchCamera in our cache.
                    val name = uri.lastPathSegment
                    if (name != null && Regex("shot_[0-9]+[.]jpg").matches(name)) {
                        File(File(context.cacheDir, "camera"), name).delete()
                    }
                }
            }
        }
    }

    fun launchCamera() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "shot_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "com.lovenote.app.fileprovider", file)
        cameraTarget = uri
        runCatching { cameraLauncher.launch(uri) }.onFailure {
            file.delete()
            cameraTarget = null
            scope.launch { snackbar.showSnackbar(context.getString(R.string.chat_camera_failed)) }
        }
    }

    fun stopAndSendVoice() {
        val result = runCatching { recorder.stop() }.getOrNull()
        recording = false
        view.giveFeedback(if (result != null) Haptic.CONFIRM else Haptic.REJECT)
        if (result == null) scope.launch {
            snackbar.showSnackbar(context.getString(R.string.chat_recording_failed))
        }
        result?.let { (audio, duration) ->
            vm.sendVoiceDraft(audio, duration)
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            runCatching { recorder.start() }.onSuccess {
                recording = true
                recordSeconds = 0
                view.giveFeedback(Haptic.CONFIRM)
            }.onFailure {
                scope.launch { snackbar.showSnackbar(context.getString(R.string.chat_recording_failed)) }
            }
        } else {
            scope.launch { snackbar.showSnackbar(context.getString(R.string.chat_microphone_denied)) }
        }
    }

    // Recording timer with auto-stop at the length limit.
    LaunchedEffect(recording) {
        while (recording) {
            delay(1_000)
            recordSeconds++
            if (recordSeconds >= VoiceRecorder.MAX_SECONDS) stopAndSendVoice()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                expandedHeight = 52.dp,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(
                            name = partner?.name ?: "",
                            photoUrl = partner?.photoUrl ?: "",
                            size = 32.dp,
                        )
                        Column(modifier = Modifier.padding(start = 10.dp)) {
                            Text(
                                text = partner?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.chat_default_name),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            if (partnerTyping) {
                                TypingDots()
                            } else {
                                val subtitle = presenceLabel(partner?.lastActiveMillis, presenceNow)
                                    ?: anniversary?.let { stringResource(R.string.chat_subtitle_days_together, daysTogether(it)) }
                                subtitle?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (it == stringResource(R.string.presence_active_now)) {
                                            Color(0xFF4CAF50)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {
                    var pendingCallVideo by rememberSaveable { mutableStateOf<Boolean?>(null) }
                    val permissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestMultiplePermissions(),
                    ) {
                        val video = pendingCallVideo
                        pendingCallVideo = null
                        if (video != null) {
                            if (context.hasCallPermissions(video)) {
                                CallManager.startCall(context, video)
                            } else {
                                view.giveFeedback(Haptic.REJECT)
                                android.widget.Toast.makeText(
                                    context,
                                    if (video) R.string.call_video_permission else R.string.call_audio_permission,
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }

                    fun requestCall(video: Boolean) {
                        if (CallManager.state != CallManager.State.Idle || pendingCallVideo != null) return
                        view.giveFeedback()
                        if (context.hasCallPermissions(video)) {
                            CallManager.startCall(context, video)
                        } else {
                            pendingCallVideo = video
                            permissionLauncher.launch(callPermissions(video))
                        }
                    }

                    IconButton(onClick = { requestCall(false) }) {
                        Icon(
                            Icons.Filled.Call,
                            contentDescription = stringResource(R.string.content_description_voice_call),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = { requestCall(true) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_videocam),
                            contentDescription = stringResource(R.string.content_description_video_call),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    val heartPulse by rememberInfiniteTransition(label = "nudge")
                        .animateFloat(
                            initialValue = 1f,
                            targetValue = 1.18f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(750),
                                repeatMode = RepeatMode.Reverse,
                            ),
                            label = "nudgeScale",
                        )
                    var editNudge by remember { mutableStateOf(false) }
                    // tap = send the nudge, hold = customize its message
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = {
                                    scope.launch {
                                        runCatching { repository.send(AppSettings.nudgeText) }
                                            .onSuccess { view.giveFeedback(Haptic.CONFIRM) }
                                    }
                                },
                                onLongClick = { editNudge = true },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = stringResource(R.string.content_description_send_nudge),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.scale(heartPulse),
                        )
                    }
                    if (editNudge) {
                        var draft by remember { mutableStateOf(AppSettings.nudgeText) }
                        AlertDialog(
                            onDismissRequest = { editNudge = false },
                            title = { Text(stringResource(R.string.nudge_dialog_title)) },
                            text = {
                                Column {
                                    Text(
                                        stringResource(R.string.nudge_dialog_description),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    TextField(
                                        value = draft,
                                        onValueChange = { draft = it.take(80) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    AppSettings.setNudge(context, draft)
                                    editNudge = false
                                }) { Text(stringResource(R.string.save)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { editNudge = false }) { Text(stringResource(R.string.cancel)) }
                            },
                        )
                    }
                    IconButton(onClick = onSettingsClick) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.content_description_settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            if (messagesOrNull == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (visibleMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    val beat by rememberInfiniteTransition(label = "empty")
                        .animateFloat(
                            initialValue = 1f,
                            targetValue = 1.2f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(900),
                                repeatMode = RepeatMode.Reverse,
                            ),
                            label = "beat",
                        )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.content_description_heart),
                            fontSize = 48.sp,
                            modifier = Modifier
                                .scale(beat)
                                .semantics { contentDescription = "Heart" },
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.empty_chat_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.empty_chat_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            } else {
                val newestSeenMineId = visibleMessages
                    .firstOrNull { it.isMine(repository.myUid) && it.seen }
                    ?.id
                val showScrollToBottom by remember {
                    derivedStateOf {
                        listState.firstVisibleItemIndex > 2
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        reverseLayout = true,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(visibleMessages, key = { _, m -> m.id }) { index, message ->
                            // reverseLayout: chip rendered above the bubble marks a new day
                            val startsNewDay = index == visibleMessages.lastIndex ||
                                !sameDay(message.sentAt, visibleMessages[index + 1].sentAt)
                            // reversed list: index-1 is the *next* (newer) message
                            val lastOfRun = index == 0 ||
                                visibleMessages[index - 1].senderUid != message.senderUid
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(),
                            ) {
                                if (startsNewDay) DayChip(dayLabel(message.sentAt))
                                MessageRow(
                                    message = message,
                                    mine = message.isMine(repository.myUid),
                                    showCaption = lastOfRun,
                                    showSeen = message.id == newestSeenMineId,
                                    onPhotoClick = {
                                        if (!message.onceConsumed) viewingPhoto = message
                                    },
                                    playingVoice = playingVoiceId == message.id,
                                    onVoiceToggle = {
                                        val nowPlaying = VoicePlayer.toggle(
                                            context,
                                            message.id,
                                            message.body,
                                        ) { playingVoiceId = null }
                                        playingVoiceId = if (nowPlaying) message.id else null
                                    },
                                    reactionPickerOpen = reactingTo == message.id,
                                    onLongPress = { reactingTo = message.id },
                                    onDismissPicker = { reactingTo = null },
                                    myReaction = message.reactions[repository.myUid],
                                    quoteLabel = message.replySender?.let { sender ->
                                        if (sender == repository.myUid) stringResource(R.string.quote_label_you)
                                        else partner?.name?.substringBefore(' ') ?: stringResource(R.string.quote_label_them)
                                    },
                                    onReply = {
                                        reactingTo = null
                                        vm.setEditing(null)
                                        vm.setReplying(message)
                                    },
                                    onDelete = {
                                        reactingTo = null
                                        if (message.isMine(repository.myUid)) {
                                            scope.launch { runCatching { repository.delete(message.id) } }
                                        } else {
                                            hiddenIds = HiddenMessages.hide(context, message.id)
                                        }
                                    },
                                    onEdit = {
                                        reactingTo = null
                                        vm.setEditing(message)
                                        vm.setInput(message.body)
                                    },
                                    onCopy = {
                                        reactingTo = null
                                        clipboard.setText(AnnotatedString(message.body))
                                    },
                                    onReact = { emoji ->
                                        reactingTo = null
                                        scope.launch {
                                            val current = message.reactions[repository.myUid]
                                            runCatching {
                                                repository.react(
                                                    message.id,
                                                    if (current == emoji) null else emoji,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        // Loading indicator for older messages (at the oldest end of reversed list).
                        if (loadingMore) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            }
                        }
                    }
                    Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showScrollToBottom,
                            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                        ) {
                            FloatingActionButton(
                                onClick = {
                                    scope.launch { listState.animateScrollToItem(0) }
                                },
                                modifier = Modifier.padding(bottom = 16.dp),
                                shape = CircleShape,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                elevation = FloatingActionButtonDefaults.elevation(
                                    defaultElevation = 4.dp,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.content_description_scroll_to_bottom),
                                )
                            }
                        }
                    }
                }
            }

            if (pendingVoice != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (sendingVoice) R.string.chat_voice_sending else R.string.chat_voice_draft),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { vm.retryVoice() }, enabled = !sendingVoice) {
                        Text(stringResource(R.string.pairing_retry))
                    }
                    IconButton(onClick = { vm.discardVoiceDraft() }, enabled = !sendingVoice) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.content_description_cancel))
                    }
                }
            }

            // Reply banner
            replying?.let { target ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_reply),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = if (target.isMine(repository.myUid)) stringResource(R.string.quote_label_you)
                                else partner?.name?.substringBefore(' ') ?: stringResource(R.string.quote_label_them),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = Message.preview(target),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { vm.setReplying(null) }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.content_description_cancel_reply))
                        }
                    }
                }
            }

            // Editing banner
            editing?.let { target ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.editing_banner, target.body.take(40)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            vm.setEditing(null)
                            vm.setInput("")
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.content_description_cancel_edit))
                        }
                    }
                }
            }

            // Photo preview strip with the view-once toggle.
            pendingPhoto?.let { encoded ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val thumb = remember(encoded) {
                            runCatching {
                                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    ?.asImageBitmap()
                            }.getOrNull()
                        }
                        thumb?.let {
                            Image(
                                bitmap = it,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = pendingOnce,
                                    onCheckedChange = { vm.setPendingOnce(it) },
                                )
                                Text(
                                    text = stringResource(R.string.view_once),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                        IconButton(onClick = {
                            vm.setPendingPhoto(null)
                            vm.setPendingOnce(false)
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.content_description_cancel))
                        }
                        IconButton(onClick = {
                            vm.sendPendingPhoto()
                        }, enabled = !sendingPhoto) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.content_description_send_photo),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1f),
                ) {
                    if (recording) {
                        val infiniteTransition = rememberInfiniteTransition(label = "chatRec")
                        val pulse by infiniteTransition.animateFloat(
                            initialValue = 0.7f, targetValue = 1f,
                            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
                            label = "pulse",
                        )
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .scale(pulse)
                                    .background(MaterialTheme.colorScheme.error, CircleShape),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.recording_duration, recordSeconds),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (VoiceRecorder.MAX_SECONDS - recordSeconds <= 5) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                            // Waveform bars
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 4.dp),
                            ) {
                                repeat(4) { i ->
                                    val barHeight by infiniteTransition.animateFloat(
                                        initialValue = 4f,
                                        targetValue = 14f + (i * 2),
                                        animationSpec = infiniteRepeatable(
                                            tween(250 + i * 80),
                                            RepeatMode.Reverse,
                                        ),
                                        label = "bar$i",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(2.5.dp)
                                            .height(barHeight.dp)
                                            .background(
                                                MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                                                RoundedCornerShape(2.dp),
                                            ),
                                    )
                                }
                            }
                            IconButton(onClick = {
                                recorder.cancel()
                                recording = false
                                view.giveFeedback(Haptic.REJECT)
                            }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.content_description_cancel_recording),
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.Center) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 4.dp),
                                ) {
                                    TextField(
                                        value = input,
                                        onValueChange = {
                                            vm.setInput(it)
                                            val now = System.currentTimeMillis()
                                            if (it.isNotBlank() &&
                                                now - lastHeartbeat > TYPING_HEARTBEAT_MILLIS
                                            ) {
                                                lastHeartbeat = now
                                                scope.launch { runCatching { repository.setTyping() } }
                                            }
                                        },
                                        placeholder = {
                                            Text(
                                                stringResource(R.string.message_placeholder),
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                        maxLines = 4,
                                        textStyle = MaterialTheme.typography.bodyMedium,
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color.Transparent,
                                            unfocusedContainerColor = Color.Transparent,
                                            focusedIndicatorColor = Color.Transparent,
                                            unfocusedIndicatorColor = Color.Transparent,
                                            disabledIndicatorColor = Color.Transparent,
                                            cursorColor = MaterialTheme.colorScheme.primary,
                                        ),
                                    )
                                    IconButton(
                                        onClick = { launchCamera() },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_camera),
                                            contentDescription = stringResource(R.string.content_description_camera),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            photoPicker.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_gallery),
                                            contentDescription = stringResource(R.string.content_description_gallery),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                    }
                }
                Spacer(Modifier.width(8.dp))
                val sendButtonColor by animateColorAsState(
                    targetValue = when {
                        recording -> MaterialTheme.colorScheme.error
                        input.isNotBlank() -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                    },
                    animationSpec = tween(200),
                    label = "btnColor",
                )
                val sendButtonScale by animateFloatAsState(
                    targetValue = if (input.isNotBlank()) 1.05f else 1f,
                    animationSpec = spring(dampingRatio = 0.5f, stiffness = 300f),
                    label = "btnScale",
                )
                Surface(
                    modifier = Modifier
                        .size(52.dp)
                        .scale(sendButtonScale)
                        .clickable(enabled = !sending) {
                            when {
                                recording -> stopAndSendVoice()
                                input.isNotBlank() -> {
                                    vm.sendDraft()
                                }
                                else -> if (pendingVoice == null) micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                    shape = CircleShape,
                    color = sendButtonColor,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when {
                            sending -> CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                            )
                            recording -> {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.content_description_stop_recording),
                                    tint = MaterialTheme.colorScheme.onError,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            input.isNotBlank() -> {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = stringResource(R.string.content_description_send),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            else -> {
                                Icon(
                                    painter = painterResource(R.drawable.ic_mic),
                                    contentDescription = stringResource(R.string.content_description_record_voice),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    viewingPhoto?.let { photo ->
        FullscreenPhoto(
            message = photo,
            onDismiss = {
                viewingPhoto = null
                // View-once photos self-destruct after the partner sees them.
                if (photo.once && !photo.isMine(repository.myUid)) {
                    scope.launch { runCatching { repository.consumeOncePhoto(photo.id) } }
                }
            },
        )
    }
}


