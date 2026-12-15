package fr.codapps.reelsguard

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * Horloge « de confiance » : empêche de remettre les compteurs à zéro en avançant la date
 * ou l'heure du téléphone.
 *
 * Principe : entre deux lectures, le temps réellement écoulé est connu grâce au compteur
 * monotone d'Android (temps depuis le démarrage), qu'un utilisateur ne peut pas modifier.
 * Si l'heure du téléphone a sauté plus que ce temps écoulé, l'écart est mémorisé et retiré.
 *  - Heure automatique (réseau) activée : l'heure du téléphone est fiable, aucun écart.
 *  - Après un redémarrage, l'écart déjà constaté est conservé.
 * Tout reste sur l'appareil.
 */
object TrustedClock {

    private const val PREFS = "reelsguard_clock"
    /** Écart au-delà duquel un saut d'heure est considéré comme un changement manuel. */
    const val TOLERANCE_MS = 5_000L
    private const val PERSIST_EVERY_MS = 60_000L

    @Volatile private var loaded = false
    private var offset = 0L
    private var anchorWall = 0L
    private var anchorElapsed = 0L
    private var anchorBoot = -1
    private var lastPersist = 0L
    /** Appelé quand un changement manuel d'heure est détecté (journal de l'édition Famille). */
    var onManualChange: ((Context) -> Unit)? = null

    /** Calcul pur (testé) : nouvel écart à appliquer. */
    fun computeOffset(
        prevOffset: Long, anchorWall: Long, anchorElapsed: Long, anchorBoot: Int,
        wall: Long, elapsed: Long, boot: Int, autoTime: Boolean,
    ): Long {
        if (autoTime) return 0L
        if (anchorWall == 0L) return prevOffset
        if (boot != anchorBoot || boot < 0 || elapsed < anchorElapsed) return prevOffset // redémarrage : on garde l'écart
        val expected = anchorWall + (elapsed - anchorElapsed)
        val drift = wall - expected
        return if (abs(drift) > TOLERANCE_MS) prevOffset + drift else prevOffset
    }

    @Synchronized
    private fun sync(c: Context) {
        val app = c.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!loaded) {
            offset = p.getLong("offset", 0L)
            anchorWall = p.getLong("wall", 0L)
            anchorElapsed = p.getLong("elapsed", 0L)
            anchorBoot = p.getInt("boot", -1)
            loaded = true
        }
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val boot = runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)
        val auto = runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.AUTO_TIME) == 1 }.getOrDefault(true)
        val newOffset = computeOffset(offset, anchorWall, anchorElapsed, anchorBoot, wall, elapsed, boot, auto)
        val changed = newOffset != offset
        offset = newOffset
        anchorWall = wall; anchorElapsed = elapsed; anchorBoot = boot
        if (changed || elapsed - lastPersist > PERSIST_EVERY_MS || lastPersist == 0L) {
            lastPersist = elapsed
            p.edit().putLong("offset", offset).putLong("wall", wall).putLong("elapsed", elapsed).putInt("boot", boot).apply()
        }
        // Après la mise à jour : le rappel peut relire l'heure sans boucler.
        if (changed && !auto && newOffset != 0L) onManualChange?.invoke(app)
    }

    /** Heure de confiance, en millisecondes. */
    fun nowMs(c: Context): Long { sync(c); return System.currentTimeMillis() - offset }

    fun today(c: Context): LocalDate = Instant.ofEpochMilli(nowMs(c)).atZone(ZoneId.systemDefault()).toLocalDate()

    fun time(c: Context): LocalTime = Instant.ofEpochMilli(nowMs(c)).atZone(ZoneId.systemDefault()).toLocalTime()

    /** Vrai si un écart est en cours (heure du téléphone modifiée à la main). */
    fun isAdjusted(c: Context): Boolean { sync(c); return offset != 0L }
}
