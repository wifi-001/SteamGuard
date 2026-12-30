package com.dsh.steamguard

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** 轻触反馈：用系统最轻的 tick 震动，遵循用户的系统震动设置。 */
@Composable
fun rememberLightHaptic(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        {
            runCatching {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }
}
