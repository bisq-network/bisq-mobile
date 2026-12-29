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

    @Test
    fun `an intent with the shut down action is a shutdown request`() {
        val intent = Intent(context, Application::class.java).setAction(ShutdownIntent.ACTION)

        assertTrue(ShutdownIntent.isShutdownRequest(intent))
    }

    @Test
    fun `other intents are not shutdown requests`() {
        assertFalse(ShutdownIntent.isShutdownRequest(null))
        assertFalse(ShutdownIntent.isShutdownRequest(Intent(Intent.ACTION_MAIN)))
        assertFalse(ShutdownIntent.isShutdownRequest(Intent(Intent.ACTION_VIEW)))
    }

    @Test
    fun `consuming a shutdown request strips the action so it does not fire again`() {
        val intent = Intent(context, Application::class.java).setAction(ShutdownIntent.ACTION)

        val consumed = ShutdownIntent.consume(intent)

        assertNull(consumed.action)
        assertFalse(ShutdownIntent.isShutdownRequest(consumed))
        assertEquals(ShutdownIntent.ACTION, intent.action, "the original intent is left untouched")
    }

    @Test
    fun `consuming any other intent returns it unchanged`() {
        val intent = Intent(Intent.ACTION_VIEW)

        assertSame(intent, ShutdownIntent.consume(intent))
    }
}
