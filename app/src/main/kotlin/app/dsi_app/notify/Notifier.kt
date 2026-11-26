package app.dsi_app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.dsi_app.MainActivity
import app.dsi_app.R
import app.dsi_app.accounts.Account
import app.dsi_app.settings.SettingsRepository
import app.dsi_app.ui.theme.AccountPalette
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Something worth telling the user after a background refresh. [key] keeps one notification per subject. */
data class AppNotice(val key: String, val text: String)

/** Posts notices titled with the account's name and coloured with its colour (PLAN.md, background work). */
@Singleton
class Notifier @Inject constructor(@ApplicationContext private val context: Context, private val settings: SettingsRepository) {
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    fun canNotify(): Boolean = manager.areNotificationsEnabled()

    suspend fun show(account: Account, notice: AppNotice) {
        if (!account.notify || !settings.current().notifications || !canNotify()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(account.name).setContentText(notice.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
            .setColor(AccountPalette[account.colorIndex.mod(AccountPalette.size)].toInt())
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build()
        manager.notify("${account.id}:${notice.key}", 0, n)
    }

    private companion object { const val CHANNEL = "updates" }
}
