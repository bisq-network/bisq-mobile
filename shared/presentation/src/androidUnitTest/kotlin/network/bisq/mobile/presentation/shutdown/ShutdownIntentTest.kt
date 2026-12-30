package network.bisq.mobile.presentation.shutdown

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ShutdownIntentTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun appIntent() = Intent(context, Application::class.java)

    @Test
    fun `an intent the app marked as a shut down request is one`() {
        assertTrue(ShutdownIntent.isShutdownRequest(ShutdownIntent.markAsRequest(appIntent())))
    }

    /** The main activity is exported, so any app can send it this action. */
    @Test
    fun `the shut down action alone is not a request`() {
        val forged = appIntent().setAction(ShutdownIntent.ACTION)

        assertFalse(ShutdownIntent.isShutdownRequest(forged))
    }

    @Test
    fun `the shut down action with a guessed token is not a request`() {
        val forged = appIntent().setAction(ShutdownIntent.ACTION).putExtra(ShutdownIntent.EXTRA_TOKEN, "guess")

        assertFalse(ShutdownIntent.isShutdownRequest(forged))
    }

    @Test
    fun `other intents are not shutdown requests`() {
        assertFalse(ShutdownIntent.isShutdownRequest(null))
        assertFalse(ShutdownIntent.isShutdownRequest(Intent(Intent.ACTION_MAIN)))
        assertFalse(ShutdownIntent.isShutdownRequest(Intent(Intent.ACTION_VIEW)))
    }

    @Test
    fun `consuming a request strips the action and the token so it does not fire again`() {
        val intent = ShutdownIntent.markAsRequest(appIntent())

        val consumed = ShutdownIntent.consume(intent)

        assertNull(consumed.action)
        assertFalse(consumed.hasExtra(ShutdownIntent.EXTRA_TOKEN))
        assertFalse(ShutdownIntent.isShutdownRequest(consumed))
        assertEquals(ShutdownIntent.ACTION, intent.action, "the original intent is left untouched")
    }

    @Test
    fun `consuming a forged request strips it too`() {
        val forged = appIntent().setAction(ShutdownIntent.ACTION)

        assertNull(ShutdownIntent.consume(forged).action)
    }

    @Test
    fun `consuming any other intent returns it unchanged`() {
        val intent = Intent(Intent.ACTION_VIEW)

        assertSame(intent, ShutdownIntent.consume(intent))
    }
}
