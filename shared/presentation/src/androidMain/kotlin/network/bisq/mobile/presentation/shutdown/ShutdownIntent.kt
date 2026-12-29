package network.bisq.mobile.presentation.shutdown

import android.content.Intent

/**
 * The activity intent the foreground notification's "Shut down" action sends. It goes through the
 * activity, not a receiver, because terminating the app needs the activity, and Android 12+ blocks
 * starting an activity from a receiver that a notification triggered.
 */
object ShutdownIntent {
    const val ACTION = "network.bisq.mobile.action.SHUTDOWN"

    fun isShutdownRequest(intent: Intent?): Boolean = intent?.action == ACTION

    /** A copy without the shut down action, so a recreated activity doesn't ask again. */
    fun consume(intent: Intent): Intent = if (isShutdownRequest(intent)) Intent(intent).apply { action = null } else intent
}
