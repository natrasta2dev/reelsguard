package fr.codapps.reelsguard

import android.content.Context
import org.json.JSONObject

/**
 * Export / import des réglages dans un fichier JSON choisi par l'utilisateur.
 * Ne contient ni les codes (parent, ami garant), ni le diagnostic, ni l'historique des mises à jour.
 * L'historique d'utilisation n'est exporté que si demandé.
 */
object Backup {

    private val SETTINGS_PREFS = listOf(Schedule.PREFS, "reelsguard_family")
    private const val USAGE_PREFS = UsageStore.PREFS
    private const val FORMAT = 1

    fun export(c: Context, withHistory: Boolean): String {
        val root = JSONObject()
        root.put("app", "ReelsGuard").put("format", FORMAT).put("version", BuildConfig.VERSION_NAME)
            .put("edition", if (Edition.isFamily) "famille" else "perso")
        val prefs = JSONObject()
        (SETTINGS_PREFS + if (withHistory) listOf(USAGE_PREFS) else emptyList()).forEach { name ->
            prefs.put(name, dump(c, name))
        }
        if (!withHistory) {
            // Limites et quotas sans l'historique
            val u = c.getSharedPreferences(USAGE_PREFS, Context.MODE_PRIVATE).all
                .filterKeys { it.startsWith("limit_") || it.startsWith("q_") || it.startsWith("pending_") }
            prefs.put(USAGE_PREFS, JSONObject().apply { u.forEach { (k, v) -> put(k, typed(v)) } })
        }
        root.put("prefs", prefs)
        return root.toString(2)
    }

    private fun typed(v: Any?): JSONObject = JSONObject().apply {
        when (v) {
            is Boolean -> put("b", v)
            is Int -> put("i", v)
            is Long -> put("l", v)
            is Float -> put("f", v.toDouble())
            is String -> put("s", v)
            is Set<*> -> put("ss", org.json.JSONArray(v.map { it.toString() }))
        }
    }

    private fun dump(c: Context, name: String) = JSONObject().apply {
        c.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (k, v) -> put(k, typed(v)) }
    }

    /** Importe un fichier exporté. Retourne le nombre de réglages importés, ou -1 si le fichier n'est pas valide. */
    fun import(c: Context, json: String): Int {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return -1
        if (root.optString("app") != "ReelsGuard") return -1
        val prefs = root.optJSONObject("prefs") ?: return -1
        var n = 0
        val allowed = SETTINGS_PREFS + USAGE_PREFS
        prefs.keys().forEach { name ->
            if (name !in allowed) return@forEach
            val o = prefs.getJSONObject(name)
            val e = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            o.keys().forEach { k ->
                val t = o.getJSONObject(k)
                // Limites : mêmes règles que dans les réglages (une hausse ne vaut qu'à partir de demain)
                if (name == USAGE_PREFS && (k == "limit_wd" || k == "limit_we")) {
                    if (t.has("i")) { UsageStore(c).setLimit(t.getInt("i"), weekend = k == "limit_we"); n++ }
                    return@forEach
                }
                if (name == USAGE_PREFS && k.startsWith("pending_")) return@forEach
                when {
                    t.has("b") -> e.putBoolean(k, t.getBoolean("b"))
                    t.has("i") -> e.putInt(k, t.getInt("i"))
                    t.has("l") -> e.putLong(k, t.getLong("l"))
                    t.has("f") -> e.putFloat(k, t.getDouble("f").toFloat())
                    t.has("s") -> e.putString(k, t.getString("s"))
                    t.has("ss") -> t.getJSONArray("ss").let { a -> e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                    else -> return@forEach
                }
                n++
            }
            e.apply()
        }
        return n
    }
}
