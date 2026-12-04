package com.lovenote.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import com.lovenote.app.ui.OurVerseLogo
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lovenote.app.call.CallManager
import com.lovenote.app.call.CallOverlay
import com.lovenote.app.chat.ChatRepository
import com.lovenote.app.chat.ChatViewModel
import com.lovenote.app.R
import com.lovenote.app.chat.ChatScreen
import com.lovenote.app.notify.AppVisibility
import com.lovenote.app.notify.Notifier
import com.lovenote.app.notify.NotificationRoute
import com.lovenote.app.notify.notificationPreview
import com.lovenote.app.ui.giveFeedback
import com.lovenote.app.notify.NotifyState
import com.lovenote.app.settings.AppUpdateViewModel
import com.lovenote.app.settings.SettingsScreen
import com.lovenote.app.ping.PingScreen
import com.lovenote.app.stories.StoryRepository
import com.lovenote.app.stories.StoryScreen
import com.lovenote.app.us.MemoriesScreen
import com.lovenote.app.us.TodosScreen
import com.lovenote.app.us.UsRepository
import com.lovenote.app.us.UsScreen
import com.lovenote.app.us.UsViewModel
import com.lovenote.app.vibe.VibeRepository
import com.lovenote.app.vibe.VibeScreen
import com.lovenote.app.vibe.VibeViewModel
import com.lovenote.app.rituals.RitualDetailScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class HomeScreen {
    CHAT, US, MEMORIES, TODOS, SETTINGS,
    STORY, PING,
    VIBE, RITUAL_DETAIL,
}

@Composable
internal fun Home(
    coupleId: String,
    updates: AppUpdateViewModel,
    sharedTrack: String?,
    onTrackHandled: () -> Unit,
    route: NotificationRoute?,
    onRouteHandled: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val app = context.applicationContext as Application
    val chatRepository = remember(coupleId) { ChatRepository(coupleId) }
    val usRepository = remember(coupleId) { UsRepository(coupleId) }
    val vibeRepository = remember(coupleId) { VibeRepository(coupleId) }
    val storyRepository = remember(coupleId) { StoryRepository(coupleId) }
    val chatViewModel: ChatViewModel = viewModel(
        key = "chat:${chatRepository.myUid}:$coupleId",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ChatViewModel(app, chatRepository) as T
        },
    )
    val usViewModel: UsViewModel = viewModel(
        key = "us:${usRepository.myUid}:$coupleId",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                UsViewModel(usRepository) as T
        },
    )
    val vibeViewModel: VibeViewModel = viewModel(
        key = "vibe:${vibeRepository.myUid}:$coupleId",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                VibeViewModel(vibeRepository) as T
        },
    )
    val partner by remember(chatRepository) { chatRepository.partnerProfile() }.collectAsStateWithLifecycle(initialValue = null)
    val myProfile by remember(chatRepository) { chatRepository.myProfile() }.collectAsStateWithLifecycle(initialValue = null)
    var screen by remember { mutableStateOf(HomeScreen.CHAT) }

    LaunchedEffect(coupleId) {
        CallManager.watch(context, coupleId, chatRepository.myUid)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val callState = CallManager.state
    LaunchedEffect(route == null && callState == CallManager.State.Idle) {
        if (Build.VERSION.SDK_INT >= 33 && route == null && callState == CallManager.State.Idle) {
            val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("askedForNotificationPermission", false) &&
                !NotificationManagerCompat.from(context).areNotificationsEnabled()
            ) {
                prefs.edit().putBoolean("askedForNotificationPermission", true).apply()
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val backStack = remember { mutableStateListOf<HomeScreen>() }

    fun navigate(to: HomeScreen) {
        if (to != screen) {
            if (to in listOf(HomeScreen.CHAT, HomeScreen.US, HomeScreen.STORY, HomeScreen.VIBE)) {
                backStack.clear()
            } else {
                backStack.add(screen)
            }
            screen = to
        }
    }

    BackHandler(enabled = backStack.isNotEmpty()) {
        screen = backStack.removeAt(backStack.lastIndex)
    }

    LaunchedEffect(sharedTrack) {
        if (sharedTrack != null) navigate(HomeScreen.VIBE)
    }

    LaunchedEffect(route) {
        if (route == null) return@LaunchedEffect
        if (route.coupleId != coupleId) {
            onRouteHandled()
            return@LaunchedEffect
        }
        when (route.destination) {
            NotificationRoute.CHAT -> navigate(HomeScreen.CHAT)
            NotificationRoute.STORY -> navigate(HomeScreen.STORY)
            NotificationRoute.MUSIC -> navigate(HomeScreen.VIBE)
            NotificationRoute.PING -> navigate(HomeScreen.PING)
            NotificationRoute.US -> navigate(HomeScreen.US)
            NotificationRoute.ANSWER -> {
                // Give Firestore time to restore the ringing session on a cold launch.
                delay(10_000)
            }
        }
        onRouteHandled()
    }

    LaunchedEffect(screen, coupleId, route) {
        if (screen == HomeScreen.CHAT && (route == null || route.destination == NotificationRoute.CHAT)) {
            Notifier.cancelMessages(context, coupleId)
        }
    }

    LaunchedEffect(coupleId) {
        while (true) {
            runCatching { chatRepository.heartbeatPresence() }
            delay(60_000)
        }
    }

    LaunchedEffect(coupleId) {
        var firstEmission = true
        chatRepository.messages().collect { list ->
            val newest = list.firstOrNull { !it.isMine(chatRepository.myUid) }
                ?: return@collect
            val millis = newest.sentAt?.toDate()?.time ?: return@collect
            if (AppVisibility.appVisible && millis > NotifyState.lastMessageMillis(context)) {
                NotifyState.setLastMessage(context, millis)
                if (!firstEmission && !newest.seen) {
                    if (screen == HomeScreen.CHAT && CallManager.state == CallManager.State.Idle) {
                        view.giveFeedback()
                    } else if (screen != HomeScreen.CHAT) {
                        Notifier.notifyMessage(
                            context, coupleId,
                            partner?.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.default_name_partner),
                            newest.notificationPreview(context), millis,
                        )
                    }
                }
            }
            firstEmission = false
        }
    }

    val partnerName = partner?.name?.ifBlank { stringResource(R.string.default_name_partner) } ?: stringResource(R.string.default_name_partner)
    var selectedRitualId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Box {
        Scaffold(
            bottomBar = {
                Box(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                            RoundedCornerShape(20.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        BottomBarItem(
                            icon = { tint -> Icon(Icons.Filled.Email, null, tint = tint, modifier = Modifier.size(20.dp)) },
                            label = stringResource(R.string.tab_chat),
                            selected = screen == HomeScreen.CHAT || screen == HomeScreen.SETTINGS,
                            onClick = { navigate(HomeScreen.CHAT) },
                        )
                        BottomBarItem(
                            icon = { OurVerseLogo(modifier = Modifier.size(24.dp)) },
                            label = stringResource(R.string.tab_us),
                            selected = screen == HomeScreen.US || screen == HomeScreen.MEMORIES ||
                                screen == HomeScreen.TODOS || screen == HomeScreen.PING,
                            onClick = { navigate(HomeScreen.US) },
                        )
                        BottomBarItem(
                            icon = { tint -> Icon(Icons.Filled.Add, null, tint = tint, modifier = Modifier.size(20.dp)) },
                            label = stringResource(R.string.tab_story),
                            selected = screen == HomeScreen.STORY,
                            onClick = { navigate(HomeScreen.STORY) },
                        )
                        BottomBarItem(
                            icon = { tint -> Icon(Icons.Filled.Star, null, tint = tint, modifier = Modifier.size(20.dp)) },
                            label = stringResource(R.string.tab_vibe),
                            selected = screen == HomeScreen.VIBE || screen == HomeScreen.RITUAL_DETAIL,
                            onClick = { navigate(HomeScreen.VIBE) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding),
            ) {
                Crossfade(
                    targetState = screen,
                    label = "screens",
                    animationSpec = tween(durationMillis = 250),
                ) { target ->
                    when (target) {
                        HomeScreen.SETTINGS -> SettingsScreen(
                            updates = updates,
                            onBack = { navigate(HomeScreen.CHAT) },
                            onLoggedOut = onLoggedOut,
                            chatRepository = chatRepository,
                        )
                        HomeScreen.US -> UsScreen(
                            vm = usViewModel,
                            onMemoriesClick = { navigate(HomeScreen.MEMORIES) },
                            onTodosClick = { navigate(HomeScreen.TODOS) },
                            onPingClick = { navigate(HomeScreen.PING) },
                        )
                        HomeScreen.STORY -> StoryScreen(
                            repository = storyRepository,
                            onBack = { navigate(HomeScreen.CHAT) },
                        )
                        HomeScreen.PING -> PingScreen(
                            repository = usRepository,
                            onBack = { navigate(HomeScreen.US) },
                        )
                        HomeScreen.MEMORIES -> MemoriesScreen(
                            repository = usRepository,
                            onBack = { navigate(HomeScreen.US) },
                        )
                        HomeScreen.TODOS -> TodosScreen(
                            repository = usRepository,
                            onBack = { navigate(HomeScreen.US) },
                            onRemind = { title ->
                                scope.launch { runCatching { chatRepository.send(context.getString(R.string.notification_reminder, title)) } }
                            },
                        )
                        HomeScreen.CHAT -> ChatScreen(
                            vm = chatViewModel,
                            onSettingsClick = { navigate(HomeScreen.SETTINGS) },
                        )
                        HomeScreen.VIBE -> VibeScreen(
                            vm = vibeViewModel,
                            sharedTrack = sharedTrack,
                            onTrackHandled = onTrackHandled,
                            onRitualDetail = { id ->
                                selectedRitualId = id
                                navigate(HomeScreen.RITUAL_DETAIL)
                            },
                            onShareSong = { songs ->
                                songs.forEach { song ->
                                    vibeViewModel.shareSong(
                                        song.uri, song.source, song.title, song.artist,
                                        song.albumArtUrl, song.audioUrl,
                                    )
                                }
                            },
                        )
                        HomeScreen.RITUAL_DETAIL -> RitualDetailScreen(
                            repository = vibeRepository,
                            ritualId = selectedRitualId ?: "",
                            onBack = { navigate(HomeScreen.VIBE) },
                        )
                    }
                }
            }
        }
        CallOverlay(
            partnerName = partner?.name ?: stringResource(R.string.default_name_partner),
            partnerPhoto = partner?.photoUrl ?: "",
            coupleId = coupleId,
            route = route,
            onRouteHandled = onRouteHandled,
        )
    }
}

@Composable
private fun BottomBarItem(
    icon: @Composable (androidx.compose.ui.graphics.Color) -> Unit,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "scale",
    )
    val bgAlpha by animateFloatAsState(
        targetValue = if (selected) 0.14f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "bgAlpha",
    )

    val tint = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)

    Box(
        modifier = Modifier
            .scale(scale)
            .size(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = bgAlpha))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            icon(tint)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
