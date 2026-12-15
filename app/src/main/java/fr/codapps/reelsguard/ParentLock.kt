package fr.codapps.reelsguard

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Édition de l'application (fixée à la compilation). */
object Edition {
    val isFamily: Boolean get() = BuildConfig.FAMILLE
}

/**
 * Codes de déverrouillage :
 *  - édition Famille : un code par parent (jusqu'à 4 parents) ;
 *  - édition perso : le code de l'ami garant (mode strict « ami garant »).
 *
 * Les codes (4 à 8 chiffres) et le code de secours ne sont jamais stockés en clair :
 * seule une empreinte PBKDF2-SHA256 salée est conservée, sur l'appareil.
 * Après 5 essais ratés, la saisie est bloquée 1 min, puis 2, 4… jusqu'à 30 min.
 * Un code juste ouvre une session de 10 minutes.
 */
object ParentLock {

    private const val PREFS = "reelsguard_parent"
    private const val ITER = 120_000
    private const val SESSION_MS = 10 * 60_000L
    private const val FREE_TRIES = 5
    const val MAX_PARENTS = 4

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { migrate(it) }
    private fun now(c: Context) = TrustedClock.nowMs(c)

    /** Ancienne version : un seul code « pin_hash » → premier parent. */
    private fun migrate(p: android.content.SharedPreferences) {
        if (p.contains("pin_hash") && !p.contains("p_count")) {
            p.edit()
                .putInt("p_count", 1)
                .putString("p0_name", tr("Parent 1", "Parent 1"))
                .putString("p0_salt", p.getString("pin_salt", ""))
                .putString("p0_hash", p.getString("pin_hash", ""))
                .remove("pin_salt").remove("pin_hash")
                .apply()
        }
    }

    fun count(c: Context) = prefs(c).getInt("p_count", 0)
    fun hasPin(c: Context) = count(c) > 0
    fun consentGiven(c: Context) = prefs(c).getBoolean("consent", false)
    fun giveConsent(c: Context) = prefs(c).edit().putBoolean("consent", true).putLong("consent_at", now(c)).apply()

    /** L'édition Famille est-elle prête (accord donné et code créé) ? */
    fun isSetUp(c: Context) = consentGiven(c) && hasPin(c)

    /** Noms des parents (ou « Ami garant »), dans l'ordre. */
    fun names(c: Context): List<String> = (0 until count(c)).map { prefs(c).getString("p${it}_name", "")!! }

    private fun hash(secret: String, salt: ByteArray): String {
        val spec = PBEKeySpec(secret.toCharArray(), salt, ITER, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.encodeToString(key, Base64.NO_WRAP)
    }

    private fun newSalt() = ByteArray(16).also { SecureRandom().nextBytes(it) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    fun isValidPin(pin: String) = pin.length in 4..8 && pin.all { it.isDigit() }

    /** Premier code (configuration) : crée le parent n°1 et retourne le code de secours à afficher. */
    fun createFirst(c: Context, name: String, pin: String): String {
        require(isValidPin(pin))
        prefs(c).edit().putInt("p_count", 0).apply()
        addParent(c, name, pin)
        return newRecovery(c)
    }

    /** Ajoute un parent ; retourne son numéro, ou -1 si le maximum est atteint. */
    fun addParent(c: Context, name: String, pin: String): Int {
        require(isValidPin(pin))
        val p = prefs(c)
        val i = p.getInt("p_count", 0)
        if (i >= MAX_PARENTS) return -1
        val salt = newSalt()
        p.edit().putString("p${i}_name", name.trim().ifEmpty { tr("Parent ${i + 1}", "Parent ${i + 1}") })
            .putString("p${i}_salt", b64(salt)).putString("p${i}_hash", hash(pin, salt))
            .putInt("p_count", i + 1).putInt("fails", 0).putLong("lock_until", 0L)
            .apply()
        openSession(c, i)
        return i
    }

    /** Change le code du parent [index]. */
    fun setPin(c: Context, index: Int, pin: String) {
        require(isValidPin(pin))
        val salt = newSalt()
        prefs(c).edit().putString("p${index}_salt", b64(salt)).putString("p${index}_hash", hash(pin, salt)).apply()
    }

    /** Retire un parent (il en reste toujours au moins un). */
    fun removeParent(c: Context, index: Int): Boolean {
        val p = prefs(c)
        val n = p.getInt("p_count", 0)
        if (n <= 1 || index !in 0 until n) return false
        val e = p.edit()
        for (i in index until n - 1) {
            for (f in listOf("name", "salt", "hash")) e.putString("p${i}_$f", p.getString("p${i + 1}_$f", ""))
        }
        for (f in listOf("name", "salt", "hash")) e.remove("p${n - 1}_$f")
        e.putInt("p_count", n - 1).apply()
        val sp = sessionParent(c)
        when {
            sp == index -> closeSession(c)
            sp > index -> p.edit().putInt("session_parent", sp - 1).apply()
        }
        return true
    }

    /** Efface tous les codes (édition perso : retrait de l'ami garant). */
    fun clearAll(c: Context) {
        val consent = consentGiven(c)
        prefs(c).edit().clear().putBoolean("consent", consent).apply()
    }

    /** Nouveau code de secours (3 groupes de 4 caractères sans lettres ambiguës), à afficher une seule fois. */
    fun newRecovery(c: Context): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val r = SecureRandom()
        val code = (0 until 3).joinToString("-") { (0 until 4).map { alphabet[r.nextInt(alphabet.length)] }.joinToString("") }
        val rsalt = newSalt()
        prefs(c).edit().putString("rec_salt", b64(rsalt)).putString("rec_hash", hash(normalizeRecovery(code), rsalt)).apply()
        return code
    }

    private fun normalizeRecovery(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

    /** Millisecondes avant de pouvoir réessayer, ou 0. */
    fun lockedForMs(c: Context): Long = (prefs(c).getLong("lock_until", 0L) - now(c)).coerceAtLeast(0L)

    enum class Result { OK, WRONG, LOCKED }

    fun checkPin(c: Context, pin: String): Result {
        if (lockedForMs(c) > 0) return Result.LOCKED
        val p = prefs(c)
        for (i in 0 until p.getInt("p_count", 0)) {
            val salt = p.getString("p${i}_salt", null)?.takeIf { it.isNotEmpty() }?.let(::unb64) ?: continue
            if (hash(pin, salt) == p.getString("p${i}_hash", null)) {
                p.edit().putInt("fails", 0).apply()
                openSession(c, i)
                return Result.OK
            }
        }
        fail(c); return Result.WRONG
    }

    /** Vérifie le code de secours ; si juste, une session s'ouvre pour choisir un nouveau code. */
    fun checkRecovery(c: Context, code: String): Result {
        if (lockedForMs(c) > 0) return Result.LOCKED
        val p = prefs(c)
        val salt = p.getString("rec_salt", null)?.let(::unb64) ?: return Result.WRONG
        return if (hash(normalizeRecovery(code), salt) == p.getString("rec_hash", null)) {
            p.edit().putInt("fails", 0).apply()
            openSession(c, 0)
            Result.OK
        } else {
            fail(c); Result.WRONG
        }
    }

    private fun fail(c: Context) {
        val p = prefs(c)
        val fails = p.getInt("fails", 0) + 1
        val e = p.edit().putInt("fails", fails)
        if (fails >= FREE_TRIES) e.putLong("lock_until", now(c) + lockoutMinutes(fails) * 60_000L)
        e.apply()
        UsageStore(c).logEvent(UsageStore.EV_PIN_FAIL)
    }

    /** Durée du blocage après [fails] essais ratés : 1, 2, 4, 8, 16 puis 30 min (testé). */
    fun lockoutMinutes(fails: Int): Int = if (fails < FREE_TRIES) 0 else minOf(30, 1 shl (fails - FREE_TRIES).coerceAtMost(5))

    // ---------- session ----------

    fun openSession(c: Context, parent: Int = 0) =
        prefs(c).edit().putLong("session_until", now(c) + SESSION_MS).putInt("session_parent", parent).apply()

    fun closeSession(c: Context) = prefs(c).edit().putLong("session_until", 0L).apply()
    fun sessionActive(c: Context) = now(c) < prefs(c).getLong("session_until", 0L)
    fun sessionUntil(c: Context) = prefs(c).getLong("session_until", 0L)
    fun sessionParent(c: Context) = prefs(c).getInt("session_parent", 0)
}
