package fr.codapps.reelsguard

import android.content.Context
import java.time.DayOfWeek

/**
 * Motivation : badges, points d'expérience, niveaux et défis de la semaine.
 * Tout est calculé à partir des statistiques locales ; rien n'est partagé.
 */
object Achievements {

    private const val PREFS = "reelsguard_badges"

    data class Badge(val id: String, val icon: String, val title: String, val desc: String, val unlocked: Boolean)

    data class Challenge(val title: String, val progress: Int, val goal: Int, val done: Boolean, val lowerIsBetter: Boolean = false)

    data class Level(val level: Int, val xp: Long, val levelStart: Long, val nextLevel: Long)

    /** Points : 1 par minute récupérée, 20 par jour sous la limite, 10 par session Focus, 2 par ressenti noté (testé). */
    fun xp(daysUnder: Int, savedMin: Long, focusCount: Int, moods: Int): Long =
        savedMin + 20L * daysUnder + 10L * focusCount + 2L * moods

    /** Seuil du niveau n : 0, 100, 300, 600, 1000… (testé). */
    fun threshold(level: Int): Long = 50L * level * (level - 1)

    fun levelFor(xp: Long): Int {
        var n = 1
        while (threshold(n + 1) <= xp && n < 99) n++
        return n
    }

    fun level(c: Context): Level {
        val store = UsageStore(c)
        val x = xp(store.daysUnderTotal, store.savedTotalMin, Schedule(c).focusCount, store.moodsTotal)
        val n = levelFor(x)
        return Level(n, x, threshold(n), threshold(n + 1))
    }

    fun badges(c: Context): List<Badge> {
        val store = UsageStore(c)
        val schedule = Schedule(c)
        val earned = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("ids", emptySet())!!
        val streak = store.streak()
        val under = store.daysUnderTotal
        val saved = store.savedTotalMin
        val focus = schedule.focusCount
        val zeroDay = store.history(UsageStore.HISTORY_DAYS).dropLast(1)
            .any { !it.date.isBefore(store.installDate) && it.usedMs < 60_000L }
        fun b(id: String, icon: String, fr: String, en: String, dfr: String, den: String, ok: Boolean) =
            Badge(id, icon, tr(fr, en), tr(dfr, den), ok || id in earned)
        return listOf(
            b("day1", "🌱", "Premier pas", "First step", "1 jour sous ta limite", "1 day under your limit", under >= 1),
            b("streak3", "🔥", "Sur la lancée", "On a roll", "3 jours de suite sous la limite", "3 days in a row under the limit", streak >= 3),
            b("streak7", "⚡", "Une semaine", "One week", "7 jours de suite sous la limite", "7 days in a row under the limit", streak >= 7),
            b("streak30", "🏆", "Un mois", "One month", "30 jours de suite sous la limite", "30 days in a row under the limit", streak >= 30),
            b("under30", "🎯", "Régulier", "Consistent", "30 jours sous la limite au total", "30 days under the limit in total", under >= 30),
            b("zero", "🧘", "Journée libre", "Free day", "Une journée sans vidéos courtes", "A day without short videos", zeroDay),
            b("saved5h", "⏱️", "5 heures", "5 hours", "5 h récupérées", "5 h won back", saved >= 300),
            b("saved24h", "🌍", "Une journée entière", "A whole day", "24 h récupérées", "24 h won back", saved >= 1440),
            b("saved100h", "🚀", "100 heures", "100 hours", "100 h récupérées", "100 h won back", saved >= 6000),
            b("focus1", "🔕", "Concentré", "Focused", "Première session Focus", "First Focus session", focus >= 1),
            b("focus10", "🧠", "Maître du Focus", "Focus master", "10 sessions Focus", "10 Focus sessions", focus >= 10),
            b("mood10", "💬", "À l'écoute", "Self-aware", "10 ressentis notés", "10 moods logged", store.moodsTotal >= 10),
        )
    }

    /** Défis de la semaine en cours (lundi → dimanche). */
    fun challenges(c: Context): List<Challenge> {
        val store = UsageStore(c)
        val today = store.today()
        val monday = today.with(DayOfWeek.MONDAY)
        val days = store.history(7).filter { !it.date.isBefore(monday) && !it.date.isBefore(store.installDate) }
        val finished = days.filter { it.date.isBefore(today) }
        val under = finished.count { it.usedMs < it.limitMin * 60_000L }
        val videos = days.sumOf { it.videos }
        val free = finished.count { it.usedMs < 60_000L }
        return listOf(
            Challenge(tr("5 jours sous ta limite", "5 days under your limit"), under.coerceAtMost(5), 5, under >= 5),
            Challenge(tr("Moins de 150 vidéos cette semaine", "Fewer than 150 videos this week"), videos, 150, videos < 150 && today.dayOfWeek == DayOfWeek.SUNDAY, lowerIsBetter = true),
            Challenge(tr("Une journée sans vidéos courtes", "One day without short videos"), free.coerceAtMost(1), 1, free >= 1),
        )
    }

    /** Vérifie les nouveaux badges (une fois par minute) et prévient l'utilisateur. */
    fun checkAndNotify(c: Context) {
        runCatching {
            val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val earned = p.getStringSet("ids", emptySet())!!
            val now = badges(c).filter { it.unlocked }
            val fresh = now.filter { it.id !in earned }
            if (fresh.isEmpty()) return
            p.edit().putStringSet("ids", earned + fresh.map { it.id }).apply()
            // Pas de notification pour les badges déjà mérités avant cette version
            if (!p.getBoolean("init", false)) { p.edit().putBoolean("init", true).apply(); return }
            fresh.forEach { Notifier(c).badge("${it.icon} ${it.title}", it.desc) }
        }.onFailure { Diagnostics.logError(c, "badges", it) }
    }
}
