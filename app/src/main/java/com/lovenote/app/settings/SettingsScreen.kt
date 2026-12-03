package com.lovenote.app.settings

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.firebase.auth.FirebaseAuth
import com.lovenote.app.R
import com.lovenote.app.auth.AuthRepository
import com.lovenote.app.chat.ChatRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    updates: AppUpdateViewModel,
    onBack: () -> Unit,
    onLoggedOut: () -> Unit,
    chatRepository: ChatRepository? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAbout by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.content_description_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsCard(title = stringResource(R.string.settings_section_appearance)) {
                ThemePreview()
                Spacer(Modifier.height(16.dp))

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val modes = AppSettings.ThemeMode.entries
                    modes.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = AppSettings.themeMode == mode,
                            onClick = { AppSettings.setThemeMode(context, mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        ) {
                            Text(
                                when (mode) {
                                    AppSettings.ThemeMode.SYSTEM -> stringResource(R.string.theme_auto)
                                    AppSettings.ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                    AppSettings.ThemeMode.DARK -> stringResource(R.string.theme_dark)
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppSettings.ACCENTS.forEach { (name, color) ->
                        AccentSwatch(
                            selected = AppSettings.accentName == name,
                            background = Brush.linearGradient(listOf(color, color)),
                            onClick = { AppSettings.setAccent(context, name) },
                        )
                    }
                    if (AppSettings.supportsDynamic()) {
                        AccentSwatch(
                            selected = AppSettings.accentName == AppSettings.DYNAMIC,
                            background = Brush.sweepGradient(
                                AppSettings.ACCENTS.values.toList() +
                                    AppSettings.ACCENTS.values.first(),
                            ),
                            onClick = { AppSettings.setAccent(context, AppSettings.DYNAMIC) },
                        )
                    }
                }
                if (AppSettings.accentName == AppSettings.DYNAMIC) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.dynamic_color_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            if (chatRepository != null) {
                SettingsCard(title = stringResource(R.string.settings_section_relationship)) {
                    val anniversary by remember(chatRepository) { chatRepository.anniversaryMillis() }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val anniversaryText = anniversary?.let {
                        SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(Date(it))
                    } ?: stringResource(R.string.anniversary_not_set)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDatePicker = true }
                            .padding(vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.together_since), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = anniversaryText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            SettingsCard(title = stringResource(R.string.settings_section_account)) {
                val user = FirebaseAuth.getInstance().currentUser
                Text(
                    text = user?.displayName ?: "",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = user?.email ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { confirmLogout = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.log_out_button))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = !deleting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (deleting) stringResource(R.string.deleting_everything) else stringResource(R.string.delete_account_button),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                deleteError?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            NotificationSettingsCard()

            SettingsCard(title = stringResource(R.string.settings_section_app_update)) {
                AppUpdateSettings(updates)
            }

            SettingsCard(title = stringResource(R.string.settings_section_about)) {
                Text(
                    text = stringResource(R.string.about_us),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAbout = true }
                        .padding(vertical = 8.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDatePicker && chatRepository != null) {
        val dateState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { millis ->
                        scope.launch { runCatching { chatRepository.setAnniversary(millis) } }
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text(stringResource(R.string.close_button)) }
            },
            title = { Text(stringResource(R.string.about_dialog_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.about_dialog_body, updates.installedName),
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_SENDTO,
                                    Uri.parse("mailto:adhikariarun549@gmail.com"),
                                ),
                            )
                        }
                    }) {
                        Text(stringResource(R.string.about_email))
                    }
                }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_account_title)) },
            text = {
                Text(
                    stringResource(R.string.delete_account_warning),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleting = true
                    deleteError = null
                    scope.launch {
                        try {
                            AuthRepository().deleteAccount(context)
                            onLoggedOut()
                        } catch (e: Exception) {
                            deleteError = e.message ?: context.getString(R.string.delete_error_fallback)
                        } finally {
                            deleting = false
                        }
                    }
                }) {
                    Text(stringResource(R.string.delete_everything_button), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(stringResource(R.string.logout_title)) },
            text = { Text(stringResource(R.string.logout_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    scope.launch {
                        runCatching {
                            CredentialManager.create(context)
                                .clearCredentialState(ClearCredentialStateRequest())
                        }
                        FirebaseAuth.getInstance().signOut()
                        onLoggedOut()
                    }
                }) { Text(stringResource(R.string.log_out_button)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun NotificationSettingsCard() {
    val context = LocalContext.current
    val power = context.getSystemService(PowerManager::class.java)
    val manager = context.getSystemService(NotificationManager::class.java)
    val notifications = NotificationManagerCompat.from(context)
    var allowed by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    var unrestricted by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    var fullScreenAllowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())
    }
    LifecycleResumeEffect(Unit) {
        allowed = notifications.areNotificationsEnabled()
        unrestricted = power.isIgnoringBatteryOptimizations(context.packageName)
        fullScreenAllowed = Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()
        onPauseOrDispose { }
    }

    SettingsCard(title = stringResource(R.string.settings_section_notifications)) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(16.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Column {
                Text(stringResource(R.string.notification_settings_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(if (allowed) R.string.notification_settings_enabled else R.string.notification_settings_disabled),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                })
            },
        ) { Text(stringResource(R.string.notification_settings_manage)) }
        if (allowed && Build.VERSION.SDK_INT >= 34 && !fullScreenAllowed) {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.notification_settings_full_screen_summary),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    runCatching {
                        context.startActivity(Intent(
                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:${context.packageName}"),
                        ))
                    }
                },
            ) { Text(stringResource(R.string.notification_settings_full_screen)) }
        }
        HorizontalDivider(Modifier.padding(vertical = 14.dp))
        Text(stringResource(R.string.notification_settings_background), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(if (unrestricted) R.string.notifications_reliable else R.string.notifications_unreliable),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!unrestricted) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    runCatching {
                        context.startActivity(Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}"),
                        ))
                    }
                },
            ) { Text(stringResource(R.string.make_notifications_reliable)) }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** Two live chat bubbles so theme changes are visible without leaving the screen. */
@Composable
private fun ThemePreview() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                PreviewBubble(
                    text = stringResource(R.string.preview_miss_you),
                    container = MaterialTheme.colorScheme.primaryContainer,
                    textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                PreviewBubble(
                    text = stringResource(R.string.preview_miss_you_more),
                    container = MaterialTheme.colorScheme.primary,
                    textColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun PreviewBubble(text: String, container: Color, textColor: Color) {
    Box(
        modifier = Modifier
            .widthIn(max = 220.dp)
            .background(container, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, color = textColor, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AccentSwatch(
    selected: Boolean,
    background: Brush,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .background(background, CircleShape)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    Color(0x33888888)
                },
                shape = CircleShape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
