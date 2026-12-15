package fr.codapps.reelsguard

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Mode diagnostic : quand il est activé, le service note ce qu'il voit à l'écran
 * (identifiants, positions) dans l'app surveillée. Le texte peut ensuite être partagé
 * depuis l'écran principal pour ajuster la détection.
 *
 * Journal d'erreurs : les 20 dernières erreurs internes, gardées sur l'appareil pour
 * le bouton « Signaler un problème ». Rien n'est envoyé automatiquement.
 */
object Diagnostics {

    private const val PREFS = "reelsguard_diag"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STATUS = "status"
    private const val KEY_DUMP = "dump"
    private const val KEY_ERRORS = "errors"
    private const val MAX_LINES = 400
    private const val MAX_ERRORS = 20

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply()

    /** Dernier état détecté, toujours mis à jour (diagnostic actif ou non). */
    fun status(ctx: Context): String =
        prefs(ctx).getString(KEY_STATUS, null) ?: tr("Aucune détection pour l'instant", "Nothing detected yet")

    fun setStatus(ctx: Context, app: String, watching: Boolean, tabFound: Boolean) {
        val time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val yes = tr("OUI", "YES"); val no = tr("non", "no")
        val s = "$time · $app · " + tr("vidéos courtes", "short videos") + " : ${if (watching) yes else no} · " +
            tr("bouton trouvé", "button found") + " : ${if (tabFound) yes else no}"
        prefs(ctx).edit().putString(KEY_STATUS, s).apply()
    }

    fun dump(ctx: Context): String = prefs(ctx).getString(KEY_DUMP, null) ?: ""

    /**
     * Arbre de l'écran. Par défaut anonymisé : identifiants, drapeaux et positions seulement,
     * sans aucun texte affiché (pas de noms, messages, légendes…).
     */
    fun saveDump(ctx: Context, header: String, root: AccessibilityNodeInfo, withText: Boolean = false) {
        val lines = mutableListOf(header)
        walk(root, 0, lines, withText)
        prefs(ctx).edit().putString(KEY_DUMP, lines.joinToString("\n")).apply()
    }

    private fun walk(node: AccessibilityNodeInfo?, depth: Int, out: MutableList<String>, withText: Boolean) {
        if (node == null || out.size >= MAX_LINES || depth > 40) return
        if (node.isVisibleToUser) {
            val id = node.viewIdResourceName?.substringAfter(":id/") ?: "-"
            val raw = (node.text ?: node.contentDescription)?.toString()?.replace('\n', ' ')
            val label = when {
                raw.isNullOrEmpty() -> ""
                withText -> raw.take(40)
                else -> "·${raw.length}"
            }
            val r = Rect().also { node.getBoundsInScreen(it) }
            val flags = buildString {
                if (node.isClickable) append("C")
                if (node.isSelected) append("S")
                if (node.isScrollable) append("Sc")
            }
            if (id != "-" || label.isNotEmpty() || flags.isNotEmpty()) {
                out += "${" ".repeat(depth.coerceAtMost(20))}$id \"$label\" [$flags] ${r.toShortString()}"
            }
        }
        for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1, out, withText)
    }

    // ---------- journal d'erreurs ----------

    fun logError(ctx: Context, where: String, t: Throwable) {
        val p = prefs(ctx)
        val line = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) +
            " [$where] ${t.javaClass.simpleName}: ${t.message?.take(160)}" +
            (t.stackTrace.firstOrNull { it.className.startsWith("fr.codapps") }?.let { " @${it.fileName}:${it.lineNumber}" } ?: "")
        val list = (p.getString(KEY_ERRORS, "")!!.split('\n').filter { it.isNotBlank() } + line).takeLast(MAX_ERRORS)
        p.edit().putString(KEY_ERRORS, list.joinToString("\n")).apply()
    }

    fun errors(ctx: Context): List<String> = prefs(ctx).getString(KEY_ERRORS, "")!!.split('\n').filter { it.isNotBlank() }

    fun clearErrors(ctx: Context) = prefs(ctx).edit().remove(KEY_ERRORS).apply()

    // ---------- rapport anonymisé ----------

    /** Rapport sans donnée personnelle : versions, réglages activés, état de détection, erreurs. */
    fun report(ctx: Context): String {
        val s = Schedule(ctx)
        val apps = AppRules.ALL.filter { s.isAppEnabled(it) }.joinToString(", ") { it.name }
        return buildString {
            appendLine("ReelsGuard ${BuildConfig.VERSION_NAME} (${if (Edition.isFamily) "Famille" else "perso"})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Règles à distance : v${RemoteRules.version(ctx)} · heure corrigée : ${TrustedClock.isAdjusted(ctx)}")
            appendLine("Apps : $apps")
            appendLine("Respire ${s.delayEnabled} · pause ${s.pauseEnabled} · friction ${s.frictionEnabled} · strict ${s.strictEnabled}")
            appendLine("Détection : ${status(ctx)}")
            val e = errors(ctx)
            if (e.isNotEmpty()) {
                appendLine()
                appendLine("Erreurs (${e.size}) :")
                e.forEach { appendLine(it) }
            }
        }
    }

    /** Page GitHub « nouveau ticket » préremplie avec le rapport (l'utilisateur relit avant d'envoyer). */
    fun issueUrl(ctx: Context, withDump: Boolean): String {
        val body = buildString {
            appendLine(tr("**Que s'est-il passé ?**", "**What happened?**"))
            appendLine()
            appendLine()
            appendLine(tr("**Rapport automatique (anonyme)**", "**Automatic report (anonymous)**"))
            appendLine("```")
            append(report(ctx))
            appendLine("```")
            if (withDump && dump(ctx).isNotEmpty()) {
                appendLine("<details><summary>Arbre de l'écran</summary>\n\n```")
                appendLine(dump(ctx).lines().take(150).joinToString("\n"))
                appendLine("```\n</details>")
            }
        }.take(6000)
        return "https://github.com/natrasta2dev/reelsguard/issues/new?title=" +
            Uri.encode(tr("Problème : ", "Problem: ")) + "&body=" + Uri.encode(body)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
