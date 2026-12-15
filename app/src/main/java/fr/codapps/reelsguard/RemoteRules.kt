package fr.codapps.reelsguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Règles de détection à distance : quand Instagram, YouTube ou TikTok changent leur interface,
 * de nouveaux identifiants peuvent être ajoutés sans attendre une nouvelle version de l'app.
 *
 * Le fichier public rules/rules.json du dépôt GitHub est téléchargé au plus une fois par jour.
 * Aucune donnée n'est envoyée : c'est un simple téléchargement. Les règles reçues ne font
 * qu'AJOUTER des identifiants, des libellés, des navigateurs ou des sites aux règles intégrées ;
 * elles ne peuvent rien retirer ni désactiver.
 */
object RemoteRules {

    private const val URL_RULES = "https://raw.githubusercontent.com/natrasta2dev/reelsguard/main/rules/rules.json"
    private const val PREFS = "reelsguard_rules"
    private const val INTERVAL_MS = 24 * 3600_000L
    private const val MAX_BYTES = 200_000

    @Volatile var merged: List<AppRule>? = null; private set
    @Volatile var browsers: Map<String, List<String>>? = null; private set
    @Volatile var privateKeys: List<String> = emptyList(); private set
    @Volatile var adultDomains: List<String> = emptyList(); private set
    @Volatile private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Charge les dernières règles reçues (une fois par processus). */
    fun load(c: Context) {
        if (loaded) return
        loaded = true
        prefs(c).getString("json", null)?.let { runCatching { apply(it) } }
    }

    fun version(c: Context): Int = prefs(c).getInt("version", 0)

    /** Télécharge les règles si la dernière vérification date de plus de 24 h (en arrière-plan). */
    fun refresh(c: Context, force: Boolean = false) {
        val ctx = c.applicationContext
        val p = prefs(ctx)
        val now = TrustedClock.nowMs(ctx)
        if (!force && now - p.getLong("checked_at", 0L) < INTERVAL_MS) return
        p.edit().putLong("checked_at", now).apply()
        Thread {
            runCatching {
                val conn = (URL(URL_RULES).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000; readTimeout = 10_000
                    setRequestProperty("User-Agent", "ReelsGuard/${BuildConfig.VERSION_NAME}")
                }
                val body = conn.inputStream.use { s -> s.readBytes().take(MAX_BYTES).toByteArray().toString(Charsets.UTF_8) }
                conn.disconnect()
                val v = JSONObject(body).optInt("version", 0)
                if (v > p.getInt("version", 0)) {
                    apply(body)
                    p.edit().putString("json", body).putInt("version", v).apply()
                }
            }.onFailure { Diagnostics.logError(ctx, "rules", it) }
        }.start()
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

    private fun apply(json: String) {
        val o = JSONObject(json)
        val apps = o.optJSONObject("apps")
        merged = AppRules.ALL.map { base ->
            val a = apps?.optJSONObject(base.name) ?: return@map base
            base.copy(
                packages = base.packages + a.optJSONArray("packages").strings(),
                tabIds = (base.tabIds + a.optJSONArray("tabIds").strings()).distinct(),
                tabLabels = (base.tabLabels + a.optJSONArray("tabLabels").strings()).distinct(),
                viewerIds = (base.viewerIds + a.optJSONArray("viewerIds").strings()).distinct(),
                viewerTexts = (base.viewerTexts + a.optJSONArray("viewerTexts").strings()).distinct(),
                viewerIdParts = (base.viewerIdParts + a.optJSONArray("viewerIdParts").strings()).distinct(),
                markerIdParts = (base.markerIdParts + a.optJSONArray("markerIdParts").strings()).distinct(),
                viewerIdExclusions = (base.viewerIdExclusions + a.optJSONArray("viewerIdExclusions").strings()).distinct(),
            )
        }
        browsers = o.optJSONObject("browsers")?.let { b ->
            b.keys().asSequence().associateWith { k -> b.optJSONArray(k).strings() }
        }
        privateKeys = o.optJSONArray("privateKeys").strings().map { it.lowercase() }
        adultDomains = o.optJSONArray("adultDomains").strings().map { it.lowercase() }
    }
}
