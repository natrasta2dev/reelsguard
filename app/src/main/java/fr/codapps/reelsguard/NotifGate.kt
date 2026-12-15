package fr.codapps.reelsguard

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Notifications mises en attente : pendant que les vidéos courtes d'une app sont bloquées
 * (Focus, limite atteinte, hors plage, pause), ses notifications sont reportées au lieu d'attirer
 * l'attention. Elles reviennent d'elles-mêmes à la fin du blocage (ou sont reportées à nouveau).
 *
 * Facultatif : nécessite l'accès aux notifications, accordé par l'utilisateur. Le contenu des
 * notifications n'est jamais lu ni enregistré, seul le nom de l'app qui l'envoie est utilisé.
 */
class NotifGate : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        runCatching {
            val schedule = Schedule(this)
            if (!schedule.notifGateEnabled) return
            val rule = AppRules.forPackage(sbn.packageName) ?: return
            if (sbn.isOngoing) return // appels, musique en cours : jamais touchés
            if (!Guard.isBlockedNow(this, rule)) return
            snoozeNotification(sbn.key, Guard.holdMs(this))
            val p = getSharedPreferences(PREFS, MODE_PRIVATE)
            p.edit().putInt("held", p.getInt("held", 0) + 1).apply()
        }.onFailure { Diagnostics.logError(this, "notif", it) }
    }

    companion object {
        const val PREFS = "reelsguard_gate"

        /** Nombre total de notifications mises en attente (statistiques). */
        fun heldCount(c: android.content.Context) = c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getInt("held", 0)

        fun isGranted(c: android.content.Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
            return flat.split(':').any { it.startsWith(c.packageName + "/") }
        }
    }
}
