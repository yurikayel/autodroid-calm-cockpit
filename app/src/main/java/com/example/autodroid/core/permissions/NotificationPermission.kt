package com.example.autodroid.core.permissions

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * POST_NOTIFICATIONS (API 33+) is asked for right before the first radio playback, because the
 * Media3 playback service posts a media notification. Playback never waits for the answer and is
 * never blocked by a denial: without the permission the notification is simply not shown.
 */
object NotificationPermissionPolicy {
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    private val askedThisProcess = AtomicBoolean(false)

    fun shouldRequest(sdkInt: Int, granted: Boolean, alreadyAsked: Boolean): Boolean =
        sdkInt >= Build.VERSION_CODES.TIRAMISU && !granted && !alreadyAsked

    /** True once per process; the system itself stops showing the dialog after repeated denials. */
    internal fun claimRequest(sdkInt: Int, granted: Boolean): Boolean =
        shouldRequest(sdkInt, granted, askedThisProcess.get()) && askedThisProcess.compareAndSet(false, true)
}

/**
 * Returns an action to call before starting playback. It may show the system dialog once, and
 * always returns immediately so the caller starts playback in the same click.
 */
@Composable
fun rememberNotificationPermissionGate(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Denied or granted, playback already started; nothing to do.
    }
    return remember(context, launcher) {
        {
            val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, NotificationPermissionPolicy.PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
            if (NotificationPermissionPolicy.claimRequest(Build.VERSION.SDK_INT, granted)) {
                launcher.launch(NotificationPermissionPolicy.PERMISSION)
            }
        }
    }
}
