package fr.codapps.reelsguard

import android.content.Context
import android.os.SystemClock
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Temps passé, vidéos vues et limites, stockés uniquement sur l'appareil.
 *  - Temps et vidéos par jour, au total et par app (historique sur 30 jours).
 *  - Limite « semaine » et « week-end », quota propre à chaque app, temps bonus (édition Famille),
 *    banque de temps (week-end) et intention du jour.
 *  - Statistiques cumulées : jours sous la limite, temps récupéré.
 *
 * Batterie : le temps est accumulé en mémoire et écrit sur le stockage toutes les 30 s au plus.
 * Anti-triche : baisser une limite s'applique tout de suite, l'augmenter seulement le lendemain ;
 * les dates viennent de [TrustedClock].
 */
class UsageStore(context: Context) {

    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        if (!prefs.contains(KEY_INSTALL)) prefs.edit().putString(KEY_INSTALL, today().toString()).apply()
        migrateV1()
        migrateQuotas()
    }

    fun today(): LocalDate = TrustedClock.today(ctx)

    private fun isWeekend(d: LocalDate) = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY

    val installDate: LocalDate
        get() = runCatching { LocalDate.parse(prefs.getString(KEY_INSTALL, null)) }.getOrNull() ?: today()

    /**
     * Changement de jour : bilan des jours écoulés (statistiques), application des hausses de limite
     * en attente, purge de l'historique de plus de 30 jours.
     */
    private fun rolloverIfNeeded() {
        val t = today()
        val stored = prefs.getString(KEY_DAY, null)
        if (stored == t.toString()) return
        flush()
        val e = prefs.edit().putString(KEY_DAY, t.toString())
        // Bilan des jours passés depuis la dernière ouverture (au plus 30)
        val last = runCatching { LocalDate.parse(stored) }.getOrNull()
        if (last != null && last.isBefore(t)) {
            val baseline = ctx.getSharedPreferences(Schedule.PREFS, Context.MODE_PRIVATE).getInt("baseline", 120)
            var d = maxOf(last, t.minusDays(HISTORY_DAYS.toLong()))
            var under = prefs.getInt(KEY_UNDER_TOTAL, 0)
            var saved = prefs.getLong(KEY_SAVED_TOTAL, 0L)
            while (d.isBefore(t)) {
                if (!d.isBefore(installDate)) {
                    val usedMin = usedOn(d) / 60_000
                    if (usedMin < prefs.getInt("l_$d", limitFor(d))) under++
                    saved += savedMinutes(baseline, usedMin)
                }
                d = d.plusDays(1)
            }
            e.putInt(KEY_UNDER_TOTAL, under).putLong(KEY_SAVED_TOTAL, saved)
        }
        for (k in listOf(KEY_WD, KEY_WE)) {
            val pending = prefs.getInt("pending_$k", Int.MIN_VALUE)
            if (pending != Int.MIN_VALUE) e.putInt(k, pending).remove("pending_$k")
        }
        val oldest = t.minusDays(HISTORY_DAYS.toLong())
        prefs.all.keys.filter { k -> DATED.any { k.startsWith(it) } }.forEach { key ->
            val date = runCatching { LocalDate.parse(key.substring(2, 12)) }.getOrNull()
            if (date != null && date.isBefore(oldest)) e.remove(key)
        }
        e.apply()
    }

    // ---------- limites ----------

    /** Limite en semaine (minutes). */
    val weekdayLimit: Int get() { rolloverIfNeeded(); return prefs.getInt(KEY_WD, DEFAULT_LIMIT_MIN) }

    /** Limite du week-end, ou -1 si identique à la semaine. */
    val weekendLimit: Int get() { rolloverIfNeeded(); return prefs.getInt(KEY_WE, -1) }

    /** Hausse en attente pour demain, ou null. Pour le week-end, -1 = « comme la semaine ». */
    fun pending(weekend: Boolean): Int? {
        val k = "pending_" + if (weekend) KEY_WE else KEY_WD
        return if (prefs.contains(k)) prefs.getInt(k, 0) else null
    }

    fun limitFor(d: LocalDate): Int {
        val we = prefs.getInt(KEY_WE, -1)
        return if (isWeekend(d) && we >= 0) we else prefs.getInt(KEY_WD, DEFAULT_LIMIT_MIN)
    }

    /**
     * Limite du jour : limite de base + banque de temps (week-end), plafonnée par l'intention du
     * jour si elle a été donnée, puis temps bonus accordé par un parent (édition Famille).
     */
    val limitMinutes: Int
        get() {
            rolloverIfNeeded()
            val base = limitFor(today()) + bankToday()
            val intention = intentionToday()
            return (if (intention >= 0) minOf(base, intention) else base) + bonusToday()
        }

    /**
     * Change une limite (weekend = true pour le week-end ; -1 = « comme la semaine »).
     * Retourne true si appliquée tout de suite, false si programmée pour demain.
     */
    fun setLimit(minutes: Int, weekend: Boolean): Boolean {
        rolloverIfNeeded()
        val key = if (weekend) KEY_WE else KEY_WD
        val m = if (weekend && minutes < 0) -1 else minutes.coerceIn(0, 24 * 60)
        val current = if (weekend) weekendLimit else weekdayLimit
        val effCurrent = if (weekend && current < 0) weekdayLimit else current
        val effNew = if (weekend && m < 0) weekdayLimit else m
        return if (effNew <= effCurrent) {
            prefs.edit().putInt(key, m).remove("pending_$key").apply(); true
        } else {
            prefs.edit().putInt("pending_$key", m).apply(); false
        }
    }

    /** Limite fixée à l'accueil : appliquée tout de suite, même si elle est plus haute. */
    fun setInitialLimit(minutes: Int) =
        prefs.edit().putInt(KEY_WD, minutes.coerceIn(0, 24 * 60)).remove("pending_$KEY_WD").apply()

    // ---------- banque de temps ----------

    /** Bonus du week-end : part du temps non utilisé du lundi au vendredi (120 min max). */
    fun bankToday(): Int {
        val sp = ctx.getSharedPreferences(Schedule.PREFS, Context.MODE_PRIVATE)
        if (!sp.getBoolean("bank_on", false)) return 0
        val d = today()
        if (!isWeekend(d)) return 0
        val monday = d.with(DayOfWeek.MONDAY)
        val unused = (0..4).map { monday.plusDays(it.toLong()) }
            .filter { !it.isBefore(installDate) && it.isBefore(d) }
            .map { day -> prefs.getInt("l_$day", limitFor(day)).toLong() * 60_000L - usedOn(day) }
        return bankBonus(unused, sp.getInt("bank_pct", 50))
    }

    // ---------- intention du jour ----------

    /** Minutes que l'utilisateur s'est fixées ce matin, ou -1. */
    fun intentionToday(): Int = prefs.getInt("i_${today()}", -1)

    fun hasIntentionToday() = prefs.contains("i_${today()}")

    /** -1 = « comme d'habitude » (aucun plafond, mais la question n'est plus posée aujourd'hui). */
    fun setIntentionToday(minutes: Int) = prefs.edit().putInt("i_${today()}", minutes).apply()

    // ---------- quota par app ----------

    /** Minuteur propre à l'app : -1 = aucun (seule la limite commune compte), 0 = app bloquée. */
    fun appQuota(rule: AppRule): Int = prefs.getInt("q_${rule.name}", -1)

    fun setAppQuota(rule: AppRule, minutes: Int) =
        prefs.edit().putInt("q_${rule.name}", if (minutes < 0) -1 else minutes.coerceAtMost(24 * 60)).apply()

    /** Avant, 0 voulait dire « aucun minuteur » : on convertit une seule fois les anciennes valeurs. */
    private fun migrateQuotas() {
        if (prefs.getBoolean("quota_v2", false)) return
        val e = prefs.edit()
        prefs.all.forEach { (k, v) -> if (k.startsWith("q_") && v == 0) e.putInt(k, -1) }
        e.putBoolean("quota_v2", true).apply()
    }

    // ---------- temps utilisé ----------

    private fun usedKey(d: LocalDate, rule: AppRule? = null) = "u_$d" + (rule?.let { "_${it.name}" } ?: "")

    fun usedOn(d: LocalDate, rule: AppRule? = null): Long {
        val k = usedKey(d, rule)
        return prefs.getLong(k, 0L) + synchronized(pending) { pending[k] ?: 0L }
    }

    fun usedOnName(d: LocalDate, name: String): Long {
        val k = "u_${d}_$name"
        return prefs.getLong(k, 0L) + synchronized(pending) { pending[k] ?: 0L }
    }

    val usedMs: Long get() { rolloverIfNeeded(); return usedOn(today()) }

    fun usedToday(rule: AppRule): Long = usedOn(today(), rule)

    /** Temps passé sur des vidéos courtes : compte dans la limite commune et dans celle de l'app. */
    fun addUsage(rule: AppRule, deltaMs: Long) {
        if (deltaMs <= 0) return
        rolloverIfNeeded()
        val d = today()
        synchronized(pending) {
            pending.merge(usedKey(d), deltaMs) { a, b -> a + b }
            pending.merge(usedKey(d, rule), deltaMs) { a, b -> a + b }
            limitsToWrite[d.toString()] = limitFor(d)
        }
        flushIfDue()
    }

    /** Temps passé dans une app entière (édition Famille) : ne compte pas dans la limite des vidéos courtes. */
    fun addAppOnlyUsage(rule: AppRule, deltaMs: Long) {
        if (deltaMs <= 0) return
        rolloverIfNeeded()
        synchronized(pending) { pending.merge(usedKey(today(), rule), deltaMs) { a, b -> a + b } }
        flushIfDue()
    }

    private fun flushIfDue() {
        if (SystemClock.elapsedRealtime() - lastFlush > FLUSH_EVERY_MS) flush()
    }

    /** Écrit sur le stockage le temps accumulé en mémoire. */
    fun flush() {
        val toWrite: Map<String, Long>
        val limits: Map<String, Int>
        synchronized(pending) {
            lastFlush = SystemClock.elapsedRealtime()
            if (pending.isEmpty() && limitsToWrite.isEmpty()) return
            toWrite = HashMap(pending); pending.clear()
            limits = HashMap(limitsToWrite); limitsToWrite.clear()
        }
        val e = prefs.edit()
        toWrite.forEach { (k, v) -> e.putLong(k, prefs.getLong(k, 0L) + v) }
        limits.forEach { (d, l) -> e.putInt("l_$d", l) }
        e.apply()
    }

    /** Temps restant sur la limite commune. */
    val remainingMs: Long get() = (limitMinutes * 60_000L - usedMs).coerceAtLeast(0L)

    val isLimitReached: Boolean get() = remainingMs <= 0L

    /** Temps restant pour une app : le plus petit entre la limite commune et son quota propre. */
    fun remainingFor(rule: AppRule): Long {
        val q = appQuota(rule)
        if (q < 0) return remainingMs
        val qq = q + bonusToday() // 0 = bloquée, sauf temps bonus accordé par un parent
        if (qq <= 0) return 0L
        return minOf(remainingMs, (qq * 60_000L - usedToday(rule)).coerceAtLeast(0L))
    }

    // ---------- vidéos vues ----------

    fun videosOn(d: LocalDate, rule: AppRule? = null): Int = prefs.getInt("v_$d" + (rule?.let { "_${it.name}" } ?: ""), 0)

    val videosToday: Int get() = videosOn(today())

    fun addVideo(rule: AppRule) {
        rolloverIfNeeded()
        val d = today()
        prefs.edit()
            .putInt("v_$d", videosOn(d) + 1)
            .putInt("v_${d}_${rule.name}", videosOn(d, rule) + 1)
            .apply()
    }

    // ---------- temps bonus et journal (édition Famille) ----------

    fun bonusToday(): Int = prefs.getInt("b_${today()}", 0)

    fun addBonus(minutes: Int) = prefs.edit().putInt("b_${today()}", bonusToday() + minutes.coerceIn(0, 240)).apply()

    /** Compte un événement du jour (tentative de contournement, demande de temps…). */
    fun logEvent(type: String) {
        val k = "e_${today()}_$type"
        prefs.edit().putInt(k, prefs.getInt(k, 0) + 1).apply()
    }

    fun eventsOn(d: LocalDate, type: String): Int = prefs.getInt("e_${d}_$type", 0)

    // ---------- ressenti ----------

    /** Note de ressenti (1 = mal, 2 = moyen, 3 = bien) après une session de [minutes]. */
    fun addMood(minutes: Int, score: Int) {
        val k = "m_${today()}"
        val cur = prefs.getString(k, "")!!
        prefs.edit().putString(k, (if (cur.isEmpty()) "" else "$cur;") + "$minutes:${score.coerceIn(1, 3)}")
            .putInt(KEY_MOODS_TOTAL, prefs.getInt(KEY_MOODS_TOTAL, 0) + 1).apply()
    }

    /** Toutes les notes des 30 derniers jours : (minutes de la session, note). */
    fun moods(): List<Pair<Int, Int>> = (0 until HISTORY_DAYS).flatMap { i ->
        prefs.getString("m_${today().minusDays(i.toLong())}", "")!!.split(';').mapNotNull {
            val (a, b) = it.split(':').takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            val m = a.toIntOrNull() ?: return@mapNotNull null
            val s = b.toIntOrNull() ?: return@mapNotNull null
            m to s
        }
    }

    val moodsTotal: Int get() = prefs.getInt(KEY_MOODS_TOTAL, 0)

    // ---------- historique et statistiques ----------

    data class Day(val date: LocalDate, val usedMs: Long, val limitMin: Int, val videos: Int)

    /** Les [n] derniers jours, du plus ancien à aujourd'hui. */
    fun history(n: Int = 7): List<Day> {
        rolloverIfNeeded()
        return (n - 1 downTo 0).map { i ->
            val d = today().minusDays(i.toLong())
            Day(d, usedOn(d), prefs.getInt("l_$d", limitFor(d)), videosOn(d))
        }
    }

    /** Jours consécutifs, d'hier en remontant, passés sous la limite (depuis l'installation). */
    fun streak(): Int {
        val install = installDate
        var d = today().minusDays(1)
        var count = 0
        while (!d.isBefore(install) && count < HISTORY_DAYS) {
            val limit = prefs.getInt("l_$d", limitFor(d))
            if (usedOn(d) >= limit * 60_000L) break
            count++
            d = d.minusDays(1)
        }
        return count
    }

    /** Nombre total de jours terminés sous la limite (depuis l'installation). */
    val daysUnderTotal: Int get() { rolloverIfNeeded(); return prefs.getInt(KEY_UNDER_TOTAL, 0) }

    /** Temps récupéré cumulé depuis l'installation (minutes), jours terminés seulement. */
    val savedTotalMin: Long get() { rolloverIfNeeded(); return prefs.getLong(KEY_SAVED_TOTAL, 0L) }

    /** Temps récupéré sur les 7 derniers jours terminés (minutes). */
    fun savedLastWeekMin(baseline: Int): Long =
        (1..7).map { today().minusDays(it.toLong()) }.filter { !it.isBefore(installDate) }
            .sumOf { savedMinutes(baseline, usedOn(it) / 60_000) }

    /** Reprend les réglages de la version précédente (limite unique, compteur du jour). */
    private fun migrateV1() {
        if (prefs.contains("limit_min") && !prefs.contains(KEY_WD)) {
            prefs.edit().putInt(KEY_WD, prefs.getInt("limit_min", DEFAULT_LIMIT_MIN)).remove("limit_min").apply()
        }
        if (prefs.contains("used_ms")) {
            val e = prefs.edit()
            if (prefs.getString(KEY_DAY, null) == today().toString()) {
                e.putLong(usedKey(today()), prefs.getLong("used_ms", 0L))
            }
            e.remove("used_ms").apply()
        }
    }

    companion object {
        const val PREFS = "reelsguard"
        private const val KEY_DAY = "day"
        private const val KEY_INSTALL = "install"
        private const val KEY_WD = "limit_wd"
        private const val KEY_WE = "limit_we"
        private const val KEY_UNDER_TOTAL = "stat_under"
        private const val KEY_SAVED_TOTAL = "stat_saved"
        private const val KEY_MOODS_TOTAL = "stat_moods"
        const val HISTORY_DAYS = 30
        private const val FLUSH_EVERY_MS = 30_000L
        /** Préfixes des clés datées (« u_2026-12-15… »), purgées après 30 jours. */
        private val DATED = listOf("u_", "l_", "b_", "e_", "v_", "i_", "m_")
        const val EV_SETTINGS = "settings"      // page Paramètres protégée refermée
        const val EV_PRIVATE = "private"        // navigation privée bloquée
        const val EV_PIN_FAIL = "pin"           // code parent erroné
        const val EV_REQUEST = "request"        // demande de temps supplémentaire
        const val EV_RESTRICTED = "restricted"  // app ouverte pendant le couvre-feu / temps scolaire / devoirs
        const val EV_SITE = "site"              // site bloqué
        const val EV_CLOCK = "clock"            // heure du téléphone modifiée à la main
        const val EV_TASK = "task"              // tâche validée (récompense)
        const val DEFAULT_LIMIT_MIN = 60

        /** Temps accumulé en mémoire, commun à toutes les instances (même processus). */
        private val pending = HashMap<String, Long>()
        private val limitsToWrite = HashMap<String, Int>()
        @Volatile private var lastFlush = 0L

        /** Minutes récupérées un jour donné par rapport au temps d'avant (testé). */
        fun savedMinutes(baselineMin: Int, usedMin: Long): Long = (baselineMin - usedMin).coerceAtLeast(0L)

        /** Bonus de week-end à partir des millisecondes non utilisées en semaine (testé). */
        fun bankBonus(unusedMs: List<Long>, percent: Int): Int {
            val unusedMin = unusedMs.sumOf { it.coerceAtLeast(0L) } / 60_000
            return (unusedMin * percent.coerceIn(0, 100) / 100).toInt().coerceAtMost(120)
        }
    }
}
