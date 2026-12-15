package fr.codapps.reelsguard

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Lecture de l'interface des apps : sommes-nous sur des vidéos courtes, où est le bouton à cacher,
 * le navigateur est-il en navigation privée ?
 *
 * Batterie : les parcours complets de l'arbre (coûteux) sont limités en nombre d'éléments
 * et leur résultat est gardé quelques secondes.
 */
class Detector(private val screenHeight: () -> Int) {

    // Résultats mémorisés des parcours coûteux : (clé, résultat, moment)
    private var markerKey: String? = null
    private var markerResult = false
    private var markerAt = 0L
    private var privateKey: String? = null
    private var privateResult = false
    private var privateAt = 0L

    /** Vrai si l'écran affiche des vidéos courtes pour cette app. */
    fun isWatching(rule: AppRule, root: AccessibilityNodeInfo): Boolean {
        if (rule.wholeApp) return true
        val pkg = root.packageName.toString()
        if (rule.viewerIds.any { id ->
                root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").any { it.isVisibleToUser }
            }) return true

        // Textes propres au fil de vidéos, cherchés dans le haut de l'écran.
        val h = screenHeight()
        if (rule.viewerTexts.any { label ->
                root.findAccessibilityNodeInfosByText(label).any { node ->
                    node.isVisibleToUser && node.label().equals(label, ignoreCase = true) &&
                        node.bounds().top < h * rule.viewerTextMaxTop
                }
            }) return true

        if (rule.markerIdParts.isNotEmpty() && hasMarkerCached(rule, root)) return true

        // Repli : un élément quasi plein écran dont l'identifiant évoque des vidéos courtes.
        if (rule.viewerIdParts.isNotEmpty() && hasFullscreenViewer(rule, root, 0)) return true

        // Dernier repli : l'onglet concerné de la barre du bas est sélectionné.
        return findTab(rule, root)?.isSelected == true
    }

    private fun hasMarkerCached(rule: AppRule, root: AccessibilityNodeInfo): Boolean {
        val now = SystemClock.elapsedRealtime()
        val key = rule.name + "|" + root.windowId
        if (key == markerKey && now - markerAt < CACHE_MS) return markerResult
        markerResult = hasMarker(rule, root)
        markerKey = key; markerAt = now
        return markerResult
    }

    /** Parcours en largeur de l'arbre (cf. Shorts-Blocker), limité à [MAX_NODES] éléments. */
    private fun hasMarker(rule: AppRule, root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var scanned = 0
        while (queue.isNotEmpty() && scanned < MAX_NODES) {
            val n = queue.removeFirst()
            scanned++
            val id = n.viewIdResourceName?.lowercase()
            if (id != null && n.isVisibleToUser && rule.markerIdParts.any { it in id }) return true
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
        return false
    }

    private fun hasFullscreenViewer(rule: AppRule, node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 30) return false
        val id = node.viewIdResourceName?.substringAfter(":id/")?.lowercase()
        if (id != null && node.isVisibleToUser &&
            rule.viewerIdParts.any { it in id } &&
            rule.viewerIdExclusions.none { it in id } &&
            node.bounds().height() > screenHeight() * rule.fullscreenRatio
        ) return true
        for (i in 0 until node.childCount) {
            if (hasFullscreenViewer(rule, node.getChild(i), depth + 1)) return true
        }
        return false
    }

    /** Navigation privée : textes propres à ce mode dans l'interface du navigateur (hors contenu des pages). */
    fun isPrivateBrowsing(root: AccessibilityNodeInfo): Boolean {
        val now = SystemClock.elapsedRealtime()
        val key = root.packageName?.toString() + "|" + root.windowId
        if (key == privateKey && now - privateAt < CACHE_MS) return privateResult
        val keys = PRIVATE_KEYS + RemoteRules.privateKeys
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var n = 0
        var found = false
        while (queue.isNotEmpty() && n < MAX_NODES) {
            val node = queue.removeFirst(); n++
            if (node.className?.toString()?.contains("WebView") == true) continue // contenu des sites ignoré
            val t = ((node.text ?: "").toString() + " " + (node.contentDescription ?: "").toString()).lowercase()
            if (t.isNotBlank() && keys.any { it in t }) { found = true; break }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        privateKey = key; privateResult = found; privateAt = now
        return found
    }

    /** Le bouton à cacher dans la barre du bas, s'il est à l'écran. */
    fun findTab(rule: AppRule, root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (rule.wholeApp) return null
        val pkg = root.packageName.toString()
        for (id in rule.tabIds) {
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                .firstOrNull { it.isVisibleToUser }
                ?.let { return it }
        }
        return findBottomNode(root, rule.tabLabels, rule.navTopToo)
    }

    /**
     * Élément cliquable de la barre d'onglets dont le libellé commence par l'un des [labels].
     * Barre du bas uniquement, ou aussi barre du haut si [allowTop].
     */
    fun findBottomNode(root: AccessibilityNodeInfo, labels: List<String>, allowTop: Boolean = false): AccessibilityNodeInfo? {
        val h = screenHeight()
        for (label in labels) {
            for (node in root.findAccessibilityNodeInfosByText(label)) {
                if (!node.isVisibleToUser) continue
                if (!node.label().startsWith(label, ignoreCase = true)) continue
                val clickable = node.clickableSelfOrParent() ?: continue
                val top = clickable.bounds().top
                if (top > h * 0.8) return clickable
                if (allowTop && top < h * 0.25 && clickable.bounds().height() < h * 0.12) return clickable
            }
        }
        return null
    }

    fun invalidate() { markerKey = null; privateKey = null }

    companion object {
        private const val CACHE_MS = 2_500L
        private const val MAX_NODES = 400

        /** Textes qui n'apparaissent qu'en navigation privée (ou dans le menu pour l'ouvrir). */
        val PRIVATE_KEYS = listOf(
            "vous êtes en navigation privée", "onglet de navigation privée", "nouvel onglet privé", "fenêtre privée",
            "mythes courants sur la navigation privée", "mode secret", "navigation inprivate", "inprivate",
            "onglets privés", "you've gone incognito", "you’ve gone incognito", "new incognito tab",
            "new private tab", "private window", "common myths about private browsing", "secret mode",
            "private tabs", "new inprivate tab",
        )
    }
}

fun AccessibilityNodeInfo.label(): String = (text ?: contentDescription)?.toString()?.trim().orEmpty()

fun AccessibilityNodeInfo.bounds(): Rect = Rect().also { getBoundsInScreen(it) }

fun AccessibilityNodeInfo.clickableSelfOrParent(): AccessibilityNodeInfo? {
    var n: AccessibilityNodeInfo? = this
    repeat(4) {
        val cur = n ?: return null
        if (cur.isClickable) return cur
        n = cur.parent
    }
    return null
}
