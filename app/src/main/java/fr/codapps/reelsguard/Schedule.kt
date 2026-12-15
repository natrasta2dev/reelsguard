package fr.codapps.reelsguard

import android.content.Context

/**
 * Réglages de comportement, stockés sur l'appareil :
 *  - apps surveillées, jours actifs, plages horaires (aucune = toute la journée) ;
 *  - limite par session (pause forcée), écran « Respire », friction progressive,
 *    quota de vidéos, intention du matin, ressenti, banque de temps ;
 *  - mode Focus, notifications mises en attente, alternatives proposées au blocage ;
 *  - mode strict (attente ou ami garant).
 */
class Schedule(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init { migrateV1() }

    private fun now() = TrustedClock.nowMs(context)

    // ---------- apps ----------

    /** Par défaut, seuls Instagram, YouTube et TikTok sont surveillés ; les autres apps sont à activer. */
    fun isAppEnabled(rule: AppRule) = prefs.getBoolean("app_${rule.name}", rule.name in DEFAULT_APPS)

    fun setAppEnabled(rule: AppRule, on: Boolean) = prefs.edit().putBoolean("app_${rule.name}", on).apply()

    // ---------- jours (1 = lundi … 7 = dimanche) ----------

    val activeDays: Set<Int>
        get() = prefs.getString(KEY_DAYS, "1234567")!!.mapNotNull { it.digitToIntOrNull() }.toSet()

    fun toggleDay(day: Int) {
        val days = activeDays.toMutableSet()
        if (!days.add(day)) days.remove(day)
        prefs.edit().putString(KEY_DAYS, days.sorted().joinToString("")).apply()
    }

    fun isActiveToday() = TrustedClock.today(context).dayOfWeek.value in activeDays

    // ---------- plages horaires (minutes depuis minuit) ----------

    data class Window(val start: Int, val end: Int) {
        fun contains(m: Int) = if (start < end) m in start until end else m >= start || m < end
        override fun toString() = "${fmt(start)} → ${fmt(end)}"
    }

    val windows: List<Window>
        get() = parseWindows(prefs.getString(KEY_WINDOWS, "")!!)

    private fun saveWindows(list: List<Window>) =
        prefs.edit().putString(KEY_WINDOWS, list.joinToString(",") { "${it.start}-${it.end}" }).apply()

    fun addWindow(w: Window) = saveWindows(windows + w)
    fun replaceWindow(index: Int, w: Window) = saveWindows(windows.toMutableList().also { it[index] = w })
    fun removeWindow(index: Int) = saveWindows(windows.toMutableList().also { it.removeAt(index) })

    val isAllDay get() = windows.isEmpty()

    fun isInWindow(): Boolean {
        val t = TrustedClock.time(context)
        return inWindows(windows, t.hour * 60 + t.minute)
    }

    /** Texte « 08:00 → 16:00, 19:00 → 21:00 ». */
    fun windowsLabel() = if (isAllDay) tr("toute la journée", "all day") else windows.joinToString(", ")

    // ---------- limite par session (pause forcée) ----------

    var pauseEnabled: Boolean
        get() = prefs.getBoolean("pause_on", true)
        set(v) = prefs.edit().putBoolean("pause_on", v).apply()

    /** Minutes de visionnage continu avant la pause. */
    var pauseAfterMin: Int
        get() = prefs.getInt("pause_after", 15)
        set(v) = prefs.edit().putInt("pause_after", v.coerceIn(1, 240)).apply()

    /** Durée de la pause en minutes. */
    var pauseLengthMin: Int
        get() = prefs.getInt("pause_len", 5)
        set(v) = prefs.edit().putInt("pause_len", v.coerceIn(1, 240)).apply()

    /** Fin de la pause forcée en cours (heure de confiance), ou 0. */
    var pauseUntil: Long
        get() = prefs.getLong("pause_until", 0L)
        set(v) = prefs.edit().putLong("pause_until", v).apply()

    fun pauseLeftMs(): Long = (pauseUntil - now()).coerceAtLeast(0L)

    // ---------- écran « Respire » ----------

    var delayEnabled: Boolean
        get() = prefs.getBoolean("delay_on", true)
        set(v) = prefs.edit().putBoolean("delay_on", v).apply()

    var delaySeconds: Int
        get() = prefs.getInt("delay_s", 10)
        set(v) = prefs.edit().putInt("delay_s", v.coerceIn(3, 120)).apply()

    // ---------- friction progressive ----------

    var frictionEnabled: Boolean
        get() = prefs.getBoolean("friction_on", true)
        set(v) = prefs.edit().putBoolean("friction_on", v).apply()

    /** Minutes de visionnage continu avant que chaque nouvelle vidéo soit ralentie. */
    var frictionAfterMin: Int
        get() = prefs.getInt("friction_after", 10)
        set(v) = prefs.edit().putInt("friction_after", v.coerceIn(1, 120)).apply()

    // ---------- quota de vidéos ----------

    /** Nombre maximal de vidéos courtes par jour (toutes apps confondues), -1 = pas de quota. */
    var videoLimit: Int
        get() = prefs.getInt("video_limit", -1)
        set(v) = prefs.edit().putInt("video_limit", if (v < 0) -1 else v.coerceAtMost(5000)).apply()

    // ---------- intention du matin ----------

    var intentionEnabled: Boolean
        get() = prefs.getBoolean("intention_on", false)
        set(v) = prefs.edit().putBoolean("intention_on", v).apply()

    // ---------- ressenti après scroll ----------

    var moodEnabled: Boolean
        get() = prefs.getBoolean("mood_on", false)
        set(v) = prefs.edit().putBoolean("mood_on", v).apply()

    // ---------- banque de temps ----------

    var bankEnabled: Boolean
        get() = prefs.getBoolean("bank_on", false)
        set(v) = prefs.edit().putBoolean("bank_on", v).apply()

    /** Part du temps non utilisé en semaine reportée sur le week-end (en %). */
    var bankPercent: Int
        get() = prefs.getInt("bank_pct", 50)
        set(v) = prefs.edit().putInt("bank_pct", v.coerceIn(0, 100)).apply()

    // ---------- temps récupéré ----------

    /** Temps passé par jour sur ces apps avant ReelsGuard (déclaré à l'accueil), en minutes. */
    var baselineMin: Int
        get() = prefs.getInt("baseline", 120)
        set(v) = prefs.edit().putInt("baseline", v.coerceIn(0, 24 * 60)).apply()

    // ---------- alternatives proposées au blocage ----------

    /** Jusqu'à 3 « bonnes apps » proposées sur l'écran de blocage (noms de paquets). */
    var goodApps: List<String>
        get() = prefs.getString("good_apps", "")!!.split(',').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("good_apps", v.distinct().take(3).joinToString(",")).apply()

    // ---------- mode Focus ----------

    var focusUntil: Long
        get() = prefs.getLong("focus_until", 0L)
        set(v) = prefs.edit().putLong("focus_until", v).apply()

    fun focusLeftMs(): Long = (focusUntil - now()).coerceAtLeast(0L)
    fun isFocusActive() = focusLeftMs() > 0

    fun startFocus(minutes: Int) {
        focusUntil = now() + minutes * 60_000L
        prefs.edit().putInt("focus_count", focusCount + 1).apply()
    }

    fun stopFocus() { focusUntil = 0L }

    /** Nombre de sessions Focus lancées (badges). */
    val focusCount: Int get() = prefs.getInt("focus_count", 0)

    // ---------- notifications mises en attente ----------

    var notifGateEnabled: Boolean
        get() = prefs.getBoolean("notif_gate", false)
        set(v) = prefs.edit().putBoolean("notif_gate", v).apply()

    // ---------- accueil ----------

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    // ---------- mode strict ----------

    var strictEnabled: Boolean
        get() = prefs.getBoolean("strict_on", false)
        set(v) = prefs.edit().putBoolean("strict_on", v).apply()

    /** Édition perso : le mode strict s'ouvre avec le code d'un ami garant au lieu de l'attente de 2 min. */
    var friendMode: Boolean
        get() = prefs.getBoolean("strict_friend", false)
        set(v) = prefs.edit().putBoolean("strict_friend", v).apply()

    /** Demande de déverrouillage : effective 2 min après, valable 5 min. */
    fun requestUnlock() = prefs.edit().putLong("unlock_req", now()).apply()

    private val unlockReq get() = prefs.getLong("unlock_req", 0L)

    /** Millisecondes avant le déverrouillage, ou 0 si pas de demande en cours. */
    fun unlockWaitMs(): Long {
        val req = unlockReq
        if (req == 0L) return 0L
        return (req + UNLOCK_WAIT_MS - now()).coerceAtLeast(0L)
    }

    fun isUnlockPending() = unlockWaitMs() > 0

    /** Vrai si les réglages sont verrouillés (mode strict, ami garant ou code parent). */
    fun isLocked(): Boolean {
        // Édition Famille : tout est verrouillé, sauf pendant une session parent (code saisi).
        if (Edition.isFamily) return ParentLock.isSetUp(context) && !ParentLock.sessionActive(context)
        if (!strictEnabled) return false
        if (friendMode && ParentLock.hasPin(context)) return !ParentLock.sessionActive(context)
        val t = now()
        val opensAt = unlockReq + UNLOCK_WAIT_MS
        return !(unlockReq != 0L && t >= opensAt && t < opensAt + UNLOCK_OPEN_MS)
    }

    /** Fin de la fenêtre de déverrouillage (pour l'afficher). */
    fun unlockedUntil(): Long =
        if (friendMode && ParentLock.hasPin(context)) ParentLock.sessionUntil(context) else unlockReq + UNLOCK_WAIT_MS + UNLOCK_OPEN_MS

    private fun migrateV1() {
        if (prefs.contains("start")) {
            val s = prefs.getInt("start", 0)
            val e = prefs.getInt("end", 0)
            val edit = prefs.edit().remove("start").remove("end")
            if (s != e && !prefs.contains(KEY_WINDOWS)) edit.putString(KEY_WINDOWS, "$s-$e")
            edit.apply()
        }
    }

    companion object {
        const val PREFS = "reelsguard_schedule"
        private val DEFAULT_APPS = setOf("Reels", "Shorts", "TikTok")
        private const val KEY_DAYS = "days"
        private const val KEY_WINDOWS = "windows"
        const val UNLOCK_WAIT_MS = 2 * 60_000L
        const val UNLOCK_OPEN_MS = 5 * 60_000L

        fun fmt(min: Int) = "%02d:%02d".format(java.util.Locale.ROOT, min / 60, min % 60)

        /** Lecture du format « 480-960,1140-1260 » (testée). */
        fun parseWindows(raw: String): List<Window> = raw.split(',').mapNotNull { part ->
            val (a, b) = part.split('-').takeIf { it.size == 2 } ?: return@mapNotNull null
            val s = a.trim().toIntOrNull() ?: return@mapNotNull null
            val e = b.trim().toIntOrNull() ?: return@mapNotNull null
            if (s == e || s !in 0 until 1440 || e !in 0 until 1440) null else Window(s, e)
        }

        /** Aucune plage = toute la journée (testée). */
        fun inWindows(list: List<Window>, minuteOfDay: Int) = list.isEmpty() || list.any { it.contains(minuteOfDay) }
    }
}
