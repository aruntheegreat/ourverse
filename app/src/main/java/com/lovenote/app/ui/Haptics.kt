package com.lovenote.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

internal enum class Haptic { TAP, CONFIRM, REJECT }

internal fun View.giveFeedback(feedback: Haptic = Haptic.TAP) {
    val effect = when (feedback) {
        Haptic.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
        Haptic.CONFIRM -> if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        Haptic.REJECT -> if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
    }
    performHapticFeedback(effect)
}
