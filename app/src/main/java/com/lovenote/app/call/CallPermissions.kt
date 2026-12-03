package com.lovenote.app.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

internal fun callPermissions(video: Boolean): Array<String> = if (video) {
    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
} else {
    arrayOf(Manifest.permission.RECORD_AUDIO)
}

internal fun Context.hasCallPermissions(video: Boolean): Boolean = callPermissions(video).all {
    ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
}
