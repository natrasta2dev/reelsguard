package fr.codapps.reelsguard

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Versions web des apps surveillées, ouvertes dans un navigateur.
 *
 * L'adresse de la page est lue dans la barre d'adresse du navigateur, comparée sur l'appareil
 * aux règles ci-dessous, puis oubliée : elle n'est ni enregistrée ni transmise.
 */
object WebRules {

    /** Navigateurs pris en charge → identifiants possibles de leur barre d'adresse. */
    val BUILTIN_BROWSERS: Map<String, List<String>> = mapOf(
        "com.android.chrome" to listOf("url_bar"),
        "com.chrome.beta" to listOf("url_bar"),
        "com.brave.browser" to listOf("url_bar"),
        "com.microsoft.emmx" to listOf("url_bar"),
        "com.sec.android.app.sbrowser" to listOf("location_bar_edit_text", "custom_tab_toolbar_url_bar_text"),
        "org.mozilla.firefox" to listOf("mozac_browser_toolbar_url_view", "url_bar_title"),
        "org.mozilla.firefox_beta" to listOf("mozac_browser_toolbar_url_view"),
        "com.opera.browser" to listOf("url_field"),
        "com.opera.mini.native" to listOf("url_field"),
        "com.duckduckgo.mobile.android" to listOf("omnibarTextInput"),
        "com.vivaldi.browser" to listOf("url_bar"),
        "com.kiwibrowser.browser" to listOf("url_bar"),
    )

    /** Navigateurs intégrés + ceux ajoutés par les règles à distance. */
    val BROWSERS: Map<String, List<String>> get() = RemoteRules.browsers?.let { extra ->
        (BUILTIN_BROWSERS.keys + extra.keys).associateWith { (BUILTIN_BROWSERS[it].orEmpty() + extra[it].orEmpty()).distinct() }
    } ?: BUILTIN_BROWSERS

    fun isBrowser(pkg: String) = pkg in BROWSERS

    /** Hôte d'une adresse (« m.youtube.com/shorts » → « youtube.com »). */
    fun hostOf(rawUrl: String): String = rawUrl.lowercase().trim()
        .removePrefix("https://").removePrefix("http://")
        .removePrefix("www.").removePrefix("m.").removePrefix("mobile.")
        .substringBefore('/').substringBefore('?').substringBefore(':')

    /** Vrai si [host] est [domain] ou l'un de ses sous-domaines. */
    fun hostMatches(host: String, domain: String): Boolean {
        val d = domain.lowercase().trim().removePrefix("www.").removePrefix("*.")
        return d.isNotEmpty() && (host == d || host.endsWith(".$d"))
    }

    /** Édition Famille : site bloqué par le parent ou site pour adultes (liste intégrée + règles à distance). */
    fun isBlockedSite(rawUrl: String, parentList: Collection<String>, adultFilter: Boolean): Boolean {
        val host = hostOf(rawUrl)
        if (host.isEmpty() || '.' !in host) return false
        if (parentList.any { hostMatches(host, it) }) return true
        if (!adultFilter) return false
        if ((ADULT_DOMAINS + RemoteRules.adultDomains).any { hostMatches(host, it) }) return true
        val label = host.substringBeforeLast('.')
        return ADULT_KEYWORDS.any { it in label }
    }

    /** Principaux sites pour adultes ; les mots-clés couvrent le reste. Complétée à distance. */
    val ADULT_DOMAINS = listOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "youporn.com", "redtube.com", "tube8.com",
        "spankbang.com", "eporner.com", "txxx.com", "hqporner.com", "beeg.com", "porntrex.com", "tnaflix.com",
        "youjizz.com", "motherless.com", "onlyfans.com", "fansly.com", "chaturbate.com", "stripchat.com",
        "bongacams.com", "livejasmin.com", "cam4.com", "camsoda.com", "myfreecams.com", "brazzers.com",
        "rule34.xxx", "e-hentai.org", "nhentai.net", "hanime.tv", "jacquieetmichel.net", "jacquieetmicheltv.net",
        "dorcelclub.com", "porn.com", "sex.com", "xxx.com", "literotica.com", "f95zone.to",
    )

    private val ADULT_KEYWORDS = listOf("porn", "xxx", "xvideo", "xnxx", "hentai", "camgirl", "nsfw", "sexcam", "redtube")

    /** Adresse affichée dans la barre du navigateur, ou null si elle n'est pas visible. */
    fun readUrl(root: AccessibilityNodeInfo, pkg: String): String? {
        for (id in BROWSERS[pkg].orEmpty()) {
            val node = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").firstOrNull() ?: continue
            val txt = node.text?.toString()?.trim()
            if (!txt.isNullOrEmpty() && !node.isFocused) return txt // ignorée pendant la saisie
        }
        return null
    }

    /** Résultat : l'app concernée, et vrai si la page est un fil de vidéos courtes. */
    data class Match(val rule: AppRule, val watching: Boolean)

    fun match(rawUrl: String): Match? {
        val url = rawUrl.lowercase().trim()
            .removePrefix("https://").removePrefix("http://")
            .removePrefix("www.").removePrefix("m.").removePrefix("mobile.")
        val host = url.substringBefore('/').substringBefore('?')
        val path = "/" + url.substringAfter('/', "")

        fun h(vararg domains: String) = domains.any { host == it || host.endsWith(".$it") }

        val m = when {
            h("instagram.com") -> Match(AppRules.INSTAGRAM,
                path.startsWith("/reels") || path.startsWith("/reel/"))
            h("youtube.com") -> Match(AppRules.YOUTUBE, path.startsWith("/shorts"))
            h("youtu.be") -> null
            h("tiktok.com") -> Match(AppRules.TIKTOK,
                // fil « Pour toi », « Abonnements », vidéos ; pas les pages de profil seules
                !(path.startsWith("/@") && "/video/" !in path))
            h("facebook.com") -> Match(AppRules.FACEBOOK,
                path.startsWith("/reel") || path.startsWith("/watch"))
            h("snapchat.com") -> Match(AppRules.SNAPCHAT, path.startsWith("/spotlight"))
            h("x.com", "twitter.com") -> Match(AppRules.X, "/video/" in path)
            h("reddit.com") -> Match(AppRules.REDDIT, false)
            h("pinterest.com", "pinterest.fr") -> Match(AppRules.PINTEREST, true)
            h("twitch.tv") -> Match(AppRules.TWITCH, true)
            h("threads.net", "threads.com") -> Match(AppRules.THREADS, true)
            else -> null
        }
        return m?.let { Match(AppRules.eff(it.rule), it.watching) }
    }
}
