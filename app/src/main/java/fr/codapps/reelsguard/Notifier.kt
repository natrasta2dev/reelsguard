package fr.codapps.reelsguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Notification discrète et silencieuse avec le temps restant, pendant le visionnage. */
class Notifier(private val ctx: Context) {

    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private var lastText: String? = null

    init {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, tr("Temps restant", "Time left"), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    fun show(text: String) {
        if (text == lastText) return
        lastText = text
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(ID, n) } // ignoré si l'autorisation de notifier est refusée
    }

    /** Édition Famille : notification permanente, pour que l'enfant sache que le contrôle parental est actif. */
    fun showParental() {
        nm.createNotificationChannel(
            NotificationChannel(PARENTAL, tr("Contrôle parental", "Parental control"), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false); setSound(null, null); enableVibration(false)
            }
        )
        val open = PendingIntent.getActivity(ctx, 3, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, PARENTAL)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle(tr("Contrôle parental actif", "Parental control on"))
            .setContentText(tr("ReelsGuard Famille limite le temps d'écran sur cet appareil.", "ReelsGuard Famille limits screen time on this device."))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(PARENTAL_ID, n) }
    }

    /** Nouveau badge débloqué. */
    fun badge(title: String, text: String) {
        nm.createNotificationChannel(
            NotificationChannel(BADGES, tr("Badges", "Badges"), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(ctx, 4, Intent(ctx, StatsActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, BADGES)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle(tr("Nouveau badge : ", "New badge: ") + title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(BADGE_ID + (title.hashCode() and 0xFFF), n) }
    }

    fun cancel() {
        if (lastText == null) return
        lastText = null
        nm.cancel(ID)
    }

    companion object {
        private const val CHANNEL = "remaining"
        private const val ID = 1
        private const val PARENTAL = "parental"
        private const val PARENTAL_ID = 3
        private const val BADGES = "badges"
        private const val BADGE_ID = 100
    }
}
