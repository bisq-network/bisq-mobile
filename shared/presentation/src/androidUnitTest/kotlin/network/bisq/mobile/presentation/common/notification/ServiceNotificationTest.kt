package network.bisq.mobile.presentation.common.notification

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ServiceNotificationTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        I18nSupport.initialize("en")
    }

    private fun pendingIntent(requestCode: Int): PendingIntent = PendingIntent.getActivity(context, requestCode, Intent(context, Application::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun build(
        contentIntent: PendingIntent = pendingIntent(1),
        shutdownIntent: PendingIntent = pendingIntent(2),
    ): Notification =
        ServiceNotification.build(
            context = context,
            smallIcon = android.R.drawable.ic_dialog_info,
            contentIntent = contentIntent,
            shutdownIntent = shutdownIntent,
        )

    @Test
    fun `shows the running title and the full explanation when expanded`() {
        val notification = build()

        assertEquals("mobile.bisqService.title".i18n(), notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("mobile.bisqService.subTitle".i18n(), notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("mobile.bisqService.subTitle".i18n(), notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
    }

    @Test
    fun `offers a single shut down action`() {
        val shutdownIntent = pendingIntent(2)

        val notification = build(shutdownIntent = shutdownIntent)

        val action = notification.actions.single()
        assertEquals("mobile.bisqService.action.shutdown".i18n(), action.title.toString())
        assertSame(shutdownIntent, action.actionIntent)
    }

    @Test
    fun `stays ongoing and opens the app when tapped`() {
        val contentIntent = pendingIntent(1)

        val notification = build(contentIntent = contentIntent)

        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertSame(contentIntent, notification.contentIntent)
    }
}
