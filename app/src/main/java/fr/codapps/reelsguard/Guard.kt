package fr.codapps.reelsguard

import android.content.Context

/** Règles de blocage communes au service, au widget et à la mise en attente des notifications. */
object Guard {

    /** Raison du blocage pour cette app, ou null si les vidéos courtes sont autorisées. */
    fun blockReason(c: Context, store: UsageStore, schedule: Schedule, rule: AppRule): String? {
        val focus = schedule.focusLeftMs()
        val pause = schedule.pauseLeftMs()
        val videoLimit = schedule.videoLimit
        return when {
            focus > 0 -> tr("Mode Focus · encore ${focus / 60_000 + 1} min", "Focus mode · ${focus / 60_000 + 1} min left")
            !schedule.isInWindow() -> tr("Hors plage horaire", "Outside allowed hours")
            store.isLimitReached -> tr("Limite atteinte", "Limit reached")
            store.remainingFor(rule) <= 0 -> tr("Quota de l'app atteint", "App limit reached")
            videoLimit >= 0 && store.videosToday >= videoLimit -> tr("Quota de vidéos atteint", "Video limit reached")
            pause > 0 -> tr("Pause : encore ${pause / 60_000 + 1} min", "Break: ${pause / 60_000 + 1} min left")
            else -> null
        }
    }

    /** Vrai si cette app est surveillée aujourd'hui et actuellement bloquée. */
    fun isBlockedNow(c: Context, rule: AppRule): Boolean {
        val s = Schedule(c)
        if (!s.isAppEnabled(rule) || !s.isActiveToday()) return false
        return blockReason(c, UsageStore(c), s, rule) != null
    }

    /** Durée pendant laquelle mettre une notification en attente (re-vérifiée à son retour). */
    fun holdMs(c: Context): Long {
        val s = Schedule(c)
        val focus = s.focusLeftMs()
        val pause = s.pauseLeftMs()
        return when {
            focus > 0 -> focus + 5_000
            pause > 0 -> pause + 5_000
            else -> 60 * 60_000L
        }
    }
}
