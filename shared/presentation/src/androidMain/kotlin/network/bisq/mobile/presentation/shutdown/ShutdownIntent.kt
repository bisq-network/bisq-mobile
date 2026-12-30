package network.bisq.mobile.presentation.shutdown

import android.content.Intent
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The activity intent the foreground notification's "Shut down" action sends. It goes through the
 * activity, not a receiver, because terminating the app needs the activity, and Android 12+ blocks
 * starting an activity from a receiver that a notification triggered.
 *
 * The main activity is exported, so any app can send it this action. Only an intent carrying this
 * process's random token counts: the token lives in the app's own PendingIntent, which other apps
 * can't read. The service notification never outlives the process, so a new token per process is enough.
 */
object ShutdownIntent {
    const val ACTION = "network.bisq.mobile.action.SHUTDOWN"
    const val EXTRA_TOKEN = "network.bisq.mobile.extra.SHUTDOWN_TOKEN"

    private const val TOKEN_BYTES = 32

    private val token: String by lazy {
        val bytes = ByteArray(TOKEN_BYTES).also { SecureRandom().nextBytes(it) }
        bytes.joinToString("") { "%02x".format(it) }
    }

    fun markAsRequest(intent: Intent): Intent = intent.setAction(ACTION).putExtra(EXTRA_TOKEN, token)

    fun isShutdownRequest(intent: Intent?): Boolean {
        if (intent?.action != ACTION) return false
        val presented = intent.getStringExtra(EXTRA_TOKEN) ?: return false
        return MessageDigest.isEqual(presented.toByteArray(), token.toByteArray())
    }

    /** A copy without the shut down action and token, forged or not, so a recreated activity doesn't act on it. */
    fun consume(intent: Intent): Intent =
        if (intent.action == ACTION) {
            Intent(intent).apply {
                action = null
                removeExtra(EXTRA_TOKEN)
            }
        } else {
            intent
        }
}
