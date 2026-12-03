package com.lovenote.app.settings

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lovenote.app.R
import kotlinx.coroutines.launch

internal class AppUpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    private val installed = application.packageManager.getPackageInfo(application.packageName, 0)
    private val installedCode = PackageInfoCompat.getLongVersionCode(installed)
    val installedName = installed.versionName ?: "?"
    val releaseNotes = Changelog.notesFor(installedCode)

    private var dismissedUpdate by mutableStateOf<Long?>(null)
    var showWhatsNew by mutableStateOf(
        isNewVersion(
            prefs.getLong("lastSeenVersion", 0L),
            installedCode,
            installed.lastUpdateTime > installed.firstInstallTime,
        ),
    )
        private set
    var checking by mutableStateOf(false)
        private set
    var available by mutableStateOf<UpdateChecker.UpdateInfo?>(null)
        private set
    var downloadFailed by mutableStateOf(false)
        private set
    @get:StringRes
    var checkStatus by mutableStateOf<Int?>(null)
        private set

    val prompt
        get() = available?.takeUnless { it.versionCode == dismissedUpdate }

    init {
        if (!showWhatsNew) markVersionSeen()
    }

    fun check() {
        if (checking) return
        checking = true
        checkStatus = null
        viewModelScope.launch {
            try {
                val latest = UpdateChecker.fetchLatest()
                if (latest == null) {
                    checkStatus = R.string.update_check_error
                } else {
                    val newer = latest.takeIf { it.versionCode > installedCode }
                    if (newer != available) downloadFailed = false
                    available = newer
                    if (newer == null) checkStatus = R.string.up_to_date
                }
            } catch (_: Exception) {
                checkStatus = R.string.update_check_error
            } finally {
                checking = false
            }
        }
    }

    fun dismissUpdate(update: UpdateChecker.UpdateInfo) {
        dismissedUpdate = update.versionCode
    }

    fun download(context: Context, update: UpdateChecker.UpdateInfo) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.url)))
            downloadFailed = false
        } catch (_: ActivityNotFoundException) {
            downloadFailed = true
        } catch (_: SecurityException) {
            downloadFailed = true
        }
    }

    fun openWhatsNew() {
        showWhatsNew = true
    }

    fun dismissWhatsNew() {
        markVersionSeen()
        showWhatsNew = false
    }

    private fun markVersionSeen() {
        prefs.edit().putLong("lastSeenVersion", installedCode).apply()
    }
}

internal fun isNewVersion(lastSeen: Long, installed: Long, packageWasUpdated: Boolean): Boolean =
    if (lastSeen > 0) installed > lastSeen else packageWasUpdated
