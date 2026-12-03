package com.lovenote.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lovenote.app.R

@Composable
internal fun AppUpdateDialogs(updates: AppUpdateViewModel) {
    val update = updates.prompt
    val context = LocalContext.current
    if (updates.showWhatsNew) {
        AlertDialog(
            onDismissRequest = updates::dismissWhatsNew,
            title = { Text(stringResource(R.string.whats_new_title, updates.installedName)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    updates.releaseNotes.forEach { note -> Text(note) }
                }
            },
            confirmButton = {
                Column {
                    if (update != null) {
                        TextButton(onClick = { updates.download(context, update) }) {
                            Text(stringResource(R.string.update_now))
                        }
                    }
                    TextButton(onClick = updates::dismissWhatsNew) {
                        Text(stringResource(R.string.whats_new_confirm))
                    }
                }
            },
        )
    } else {
        val update = update ?: return
        AlertDialog(
            onDismissRequest = { updates.dismissUpdate(update) },
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.update_available_message, update.versionName))
                    DownloadError(updates)
                }
            },
            confirmButton = {
                TextButton(onClick = { updates.download(context, update) }) {
                    Text(stringResource(R.string.download_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { updates.dismissUpdate(update) }) {
                    Text(stringResource(R.string.later_button))
                }
            },
        )
    }
}

@Composable
internal fun AppUpdateSettings(updates: AppUpdateViewModel) {
    val context = LocalContext.current
    val update = updates.available
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.installed_version, updates.installedName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
        if (update != null) {
            Text(stringResource(R.string.update_available_message, update.versionName))
            Button(
                onClick = { updates.download(context, update) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.download_button))
            }
            DownloadError(updates)
        }
        OutlinedButton(
            onClick = updates::check,
            enabled = !updates.checking,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (updates.checking) R.string.checking_updates else R.string.check_for_updates))
        }
        updates.checkStatus?.let { Text(stringResource(it)) }
        TextButton(onClick = updates::openWhatsNew, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.whats_new))
        }
    }
}

@Composable
private fun DownloadError(updates: AppUpdateViewModel) {
    if (updates.downloadFailed) {
        Text(
            text = stringResource(R.string.update_download_error),
            color = MaterialTheme.colorScheme.error,
        )
    }
}
