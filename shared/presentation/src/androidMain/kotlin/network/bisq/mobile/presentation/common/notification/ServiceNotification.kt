package network.bisq.mobile.presentation.common.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import network.bisq.mobile.i18n.i18n

/** The full foreground service notification: what keeps running, and the way to stop it. */
object ServiceNotification {
    fun build(
        context: Context,
        @DrawableRes smallIcon: Int,
        contentIntent: PendingIntent,
        shutdownIntent: PendingIntent,
    ): Notification {
        val text = "mobile.bisqService.subTitle".i18n()
        return NotificationCompat
            .Builder(context, NotificationChannels.BISQ_SERVICE)
            .setContentTitle("mobile.bisqService.title".i18n())
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(smallIcon)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .addAction(0, "mobile.bisqService.action.shutdown".i18n(), shutdownIntent)
            .build()
    }
}
