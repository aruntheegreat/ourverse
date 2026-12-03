package com.lovenote.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.lovenote.app.auth.SignInScreen
import com.lovenote.app.auth.WelcomeScreen
import com.lovenote.app.call.CallManager
import com.lovenote.app.notify.NotificationRoute
import com.lovenote.app.pairing.PairingRepository
import com.lovenote.app.pairing.PairingScreen
import com.lovenote.app.settings.AppUpdateDialogs
import com.lovenote.app.settings.AppUpdateViewModel
import com.lovenote.app.ui.theme.LoveNoteTheme

class MainActivity : ComponentActivity() {

    private var sharedTrack by mutableStateOf<String?>(null)

    private fun readSharedTrack(intent: Intent): String? {
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return null
        val track = com.lovenote.app.vibe.sharedYoutubeTrack(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
        if (track == null) {
            android.widget.Toast.makeText(this, "Share a YouTube Music song link to add it to Soundtrack.", android.widget.Toast.LENGTH_LONG).show()
        }
        return track
    }

    private fun clearSharedTrack() {
        sharedTrack = null
        if (intent.action == Intent.ACTION_SEND) intent.action = null
        intent.removeExtra(Intent.EXTRA_TEXT)
    }

    private var notificationRoute by mutableStateOf<NotificationRoute?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedTrack = readSharedTrack(intent)
        notificationRoute = NotificationRoute.from(intent)
    }

    private fun consumeNotificationRoute() {
        notificationRoute = null
        intent.removeExtra(NotificationRoute.DESTINATION)
    }

    private val updates by viewModels<AppUpdateViewModel>()

    override fun onStart() {
        super.onStart()
        updates.check()
    }

    override fun onResume() {
        super.onResume()
        com.lovenote.app.notify.AppVisibility.appVisible = true
    }

    override fun onPause() {
        com.lovenote.app.notify.AppVisibility.appVisible = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sharedTrack = readSharedTrack(intent)
        notificationRoute = NotificationRoute.from(intent)
        com.lovenote.app.settings.AppSettings.load(this)
        com.lovenote.app.notify.ListenerService.start(this)

        setContent {
            LoveNoteTheme {
                val onboardingPrefs = remember { getSharedPreferences("onboarding", MODE_PRIVATE) }
                var hasSeenWelcome by remember {
                    mutableStateOf(onboardingPrefs.getBoolean("seenWelcome", false))
                }
                var signedIn by remember {
                    mutableStateOf(FirebaseAuth.getInstance().currentUser != null)
                }

                when {
                    !hasSeenWelcome -> WelcomeScreen(onGetStarted = {
                        onboardingPrefs.edit().putBoolean("seenWelcome", true).apply()
                        hasSeenWelcome = true
                    })
                    !signedIn -> SignInScreen(onSignedIn = { signedIn = true })
                    else -> PairedGate(
                        updates = updates,
                        sharedTrack = sharedTrack,
                        onTrackHandled = ::clearSharedTrack,
                        route = notificationRoute,
                        onRouteHandled = ::consumeNotificationRoute,
                        onLoggedOut = {
                            CallManager.stopWatching()
                            consumeNotificationRoute()
                            signedIn = false
                        },
                    )
                }
                val openingCall = when (notificationRoute?.destination) {
                    NotificationRoute.CALL, NotificationRoute.ANSWER -> hasSeenWelcome && signedIn
                    else -> false
                }
                if (!openingCall && CallManager.state == CallManager.State.Idle) {
                    AppUpdateDialogs(updates)
                }
            }
        }
    }
}

@Composable
private fun PairedGate(
    updates: AppUpdateViewModel,
    sharedTrack: String?,
    onTrackHandled: () -> Unit,
    route: NotificationRoute?,
    onRouteHandled: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val repository = remember { PairingRepository() }
    var retry by remember { mutableStateOf(0) }
    val status by remember(retry) { repository.observeStatus() }
        .collectAsStateWithLifecycle(initialValue = null)

    when {
        status == null -> LoadingScreen()
        status?.connectionError == true -> Box(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.pairing_connection_error))
                TextButton(onClick = { retry++ }) {
                    Text(stringResource(R.string.pairing_retry))
                }
            }
        }
        status?.coupleId == null || status?.partnerJoined == false ->
            PairingScreen(
                waitingCode = status?.takeIf { it.coupleId != null }?.inviteCode,
                repository = repository,
                onLoggedOut = onLoggedOut,
            )
        else -> {
            val coupleId = status?.coupleId
            if (coupleId != null) {
                key(coupleId) {
                    Home(
                        coupleId = coupleId,
                        updates = updates,
                        sharedTrack = sharedTrack,
                        onTrackHandled = onTrackHandled,
                        route = route,
                        onRouteHandled = onRouteHandled,
                        onLoggedOut = onLoggedOut,
                    )
                }
            } else LoadingScreen()
        }
    }
}

@Composable
private fun LoadingScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
