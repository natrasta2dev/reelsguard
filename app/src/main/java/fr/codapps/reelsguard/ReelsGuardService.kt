package fr.codapps.reelsguard

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

/**
 * Surcouche au-dessus des apps surveillées (aucune n'est modifiée) :
 *  - compte le temps et le nombre de vidéos courtes regardées ;
 *  - bloque quand : mode Focus, hors plage horaire, limite ou quota atteint, quota de vidéos,
 *    pause forcée ; le bouton est recouvert et on sort des vidéos courtes ;
 *  - écran « Respire » avant chaque ouverture, intention du jour, friction progressive,
 *    question de ressenti après une longue session ;
 *  - mode strict : empêche d'ouvrir les pages de ReelsGuard dans les Paramètres ;
 *  - édition Famille : navigation privée, sites bloqués, couvre-feu, temps scolaire,
 *    mode devoirs, limites par app et par catégorie.
 *
 * Batterie : le service est piloté par les événements d'accessibilité. La boucle tourne chaque
 * seconde seulement quand une app concernée est au premier plan, toutes les 5 s sinon, et
 * s'arrête presque quand l'écran est éteint. Les compteurs sont écrits toutes les 30 s.
 */
class ReelsGuardService : AccessibilityService() {

    private lateinit var store: UsageStore
    private lateinit var schedule: Schedule
    private lateinit var notifier: Notifier
    private lateinit var family: FamilyConfig
    private lateinit var powerManager: PowerManager
    private lateinit var overlays: Overlays
    private lateinit var detector: Detector
    private lateinit var cover: TabCover
    private val handler = Handler(Looper.getMainLooper())

    private var currentRule: AppRule? = null
    private var currentWeb = false
    private var lastTick = 0L
    private var lastKickOut = 0L
    private var warnedFiveMin = false
    private var lastMaintenance = 0L
    private var relevantForeground = false

    // Détection stabilisée : il faut 2 s de suite pour entrer, 3 s pour sortir (évite les faux positifs)
    private var onTicks = 0
    private var offTicks = 0
    private var stableWatching = false

    // Versions web : dernière adresse lue par navigateur (la barre se masque pendant le défilement)
    private val lastUrl = HashMap<String, String>()
    private var webKicks = 0
    private var privKicks = 0

    // Session de visionnage
    private var lastWatchingAt = 0L
    private var lastBreatheAt = 0L
    private var continuousMs = 0L
    private var sessionMs = 0L
    private var sessionVideos = 0
    private var frictionVideos = 0
    private var moodAsked = false
    private var lastSwipeAt = 0L
    private var breatheEndsAt = 0L

    private val screenHeight get() = resources.displayMetrics.heightPixels

    /** Écran éteint : compteurs écrits, surcouches retirées. Écran rallumé : vérification immédiate. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                store.flush()
                idle()
                overlays.hide(Overlays.INTENTION)
                relevantForeground = false
            } else {
                handler.removeCallbacks(ticker)
                handler.post(ticker)
            }
        }
    }

    // ---------- cycle de vie ----------

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = UsageStore(this)
        schedule = Schedule(this)
        notifier = Notifier(this)
        family = FamilyConfig(this)
        powerManager = getSystemService(POWER_SERVICE) as PowerManager
        overlays = Overlays(this, handler)
        detector = Detector { screenHeight }
        cover = TabCover(this) { toast(tr("Indisponible pour l'instant", "Unavailable for now")) }
        RemoteRules.load(this)
        TrustedClock.onManualChange = { c -> if (Edition.isFamily) UsageStore(c).logEvent(UsageStore.EV_CLOCK) }
        if (Edition.isFamily) notifier.showParental()
        runCatching {
            val f = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, f, RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, f)
        }
        lastTick = SystemClock.elapsedRealtime()
        handler.post(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        if (::store.isInitialized) store.flush()
        if (::overlays.isInitialized) { idle(); overlays.hideAll() }
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::store.isInitialized) return
        val pkg = event.packageName?.toString() ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (pkg == packageName || pkg in IGNORED_PACKAGES) return
                val relevant = isRelevant(pkg)
                if (relevant && !relevantForeground) {
                    // Une app concernée vient de passer au premier plan : on réagit tout de suite.
                    handler.removeCallbacks(ticker)
                    handler.post(ticker)
                }
                relevantForeground = relevant
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val rule = currentRule ?: return
                if (rule.wholeApp || !(stableWatching || (currentWeb && onTicks > 0))) return
                if (pkg in rule.packages || (currentWeb && WebRules.isBrowser(pkg))) onSwipe(rule)
            }
        }
    }

    private fun isRelevant(pkg: String): Boolean =
        Edition.isFamily || AppRules.forPackage(pkg) != null || WebRules.isBrowser(pkg) ||
            (pkg in SETTINGS_PACKAGES && schedule.strictEnabled)

    /** Racine de l'app réellement au premier plan (ignore clavier, barre système, nos surcouches). */
    private fun foregroundRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { r ->
            val pkg = r.packageName?.toString()
            if (pkg != null && pkg !in IGNORED_PACKAGES && pkg != packageName) return r
        }
        return windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.isFocused || it.isActive }
            .firstNotNullOfOrNull { w ->
                w.root?.takeIf { r ->
                    val p = r.packageName?.toString().orEmpty()
                    Edition.isFamily || AppRules.forPackage(p) != null || WebRules.isBrowser(p)
                }
            }
    }

    // ---------- boucle principale ----------

    private val ticker = object : Runnable {
        override fun run() {
            var next = TICK_SLOW_MS
            try {
                next = tick()
            } catch (e: Exception) {
                // Une app peut changer son interface : on ne plante jamais le service pour ça.
                Diagnostics.logError(this@ReelsGuardService, "tick", e)
            }
            handler.removeCallbacks(this)
            handler.postDelayed(this, next)
        }
    }

    /** Retourne le délai avant le prochain passage. */
    private fun tick(): Long {
        val now = SystemClock.elapsedRealtime()
        val elapsed = (now - lastTick).coerceAtMost(TICK_MS * 3) // plafonné si le téléphone a dormi
        lastTick = now

        if (now - lastMaintenance > 60_000L) {
            lastMaintenance = now
            RemainingWidget.update(this, force = false)
            UpdateChecker.check(this) // limité en interne à une fois toutes les 6 h
            RemoteRules.refresh(this) // limité en interne à une fois par jour
            Achievements.checkAndNotify(this)
            if (Edition.isFamily) notifier.showParental() // reste visible en permanence
        }

        if (!powerManager.isInteractive) { idle(); return TICK_OFF_MS }
        val root = foregroundRoot()
        val pkg = root?.packageName?.toString()
        relevantForeground = pkg != null && isRelevant(pkg)

        // Mode strict : pas d'accès aux pages de ReelsGuard dans les Paramètres.
        if (root != null && schedule.isLocked() && guardSettings(root, now)) return TICK_MS

        // Édition Famille : navigation privée, sites, couvre-feu, devoirs, apps entières limitées.
        if (Edition.isFamily && root != null && ParentLock.isSetUp(this) && !ParentLock.sessionActive(this)) {
            if (familyTick(root, now, elapsed)) return TICK_MS
        }

        var rule = pkg?.let { AppRules.forPackage(it) }

        // Version web dans un navigateur : l'adresse dit de quel site et de quelle page il s'agit.
        var web = false
        var webWatching = false
        if (root != null && pkg != null && rule == null && WebRules.isBrowser(pkg)) {
            WebRules.readUrl(root, pkg)?.let { lastUrl[pkg] = it }
            lastUrl[pkg]?.let { WebRules.match(it) }?.let { m ->
                rule = m.rule; web = true; webWatching = m.watching
            }
        }

        if (rule?.name != currentRule?.name) {
            cover.remove()
            onTicks = 0; offTicks = 0; stableWatching = false
            detector.invalidate()
        }
        currentRule = rule
        currentWeb = web

        if (root == null || rule == null) {
            idle()
            endSessionIfNeeded(now)
            return if (relevantForeground) TICK_MS else TICK_SLOW_MS
        }
        val r = rule!!

        val raw = if (web) webWatching else detector.isWatching(r, root)
        if (raw) { onTicks++; offTicks = 0 } else { offTicks++; onTicks = 0 }
        if (!stableWatching && onTicks >= 2) stableWatching = true
        if (stableWatching && offTicks >= 3) stableWatching = false
        val watching = if (web || r.wholeApp) raw else stableWatching
        if (!watching) webKicks = 0
        if (!web) reportDiagnostics(r, root, raw, now)

        // App désélectionnée ou jour non actif : aucune restriction, aucun comptage.
        if (!schedule.isAppEnabled(r) || !schedule.isActiveToday()) {
            idle()
            return TICK_MS
        }

        val reason0 = Guard.blockReason(this, store, schedule, r)

        // Nouvelle ouverture (après plus d'une minute sans vidéos courtes) : intention, puis « Respire ».
        val gap = now - lastWatchingAt
        if (watching) {
            if (gap > ENTRY_GAP_MS && reason0 == null && !overlays.isShown(Overlays.BREATHE) && !overlays.isShown(Overlays.INTENTION)) {
                if (gap > SESSION_GAP_MS) newSession()
                if (schedule.intentionEnabled && !store.hasIntentionToday()) {
                    overlays.showIntention { m ->
                        store.setIntentionToday(m)
                        overlays.mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
                    }
                } else if (schedule.delayEnabled && now - lastBreatheAt > BREATHE_COOLDOWN_MS) {
                    lastBreatheAt = now
                    breatheEndsAt = now + schedule.delaySeconds * 1000L
                    overlays.showBreathe(schedule.delaySeconds) { performGlobalAction(GLOBAL_ACTION_BACK) }
                }
                if (sessionVideos == 0) onSwipe(r) // la première vidéo compte aussi
            }
            lastWatchingAt = now
        } else {
            overlays.hideBreathe(resume = false)
            overlays.hide(Overlays.FRICTION)
            overlays.hide(Overlays.INTENTION)
            endSessionIfNeeded(now)
        }

        // Écran « Respire » : compte à rebours, pas de comptage pendant ce temps.
        if (overlays.isShown(Overlays.BREATHE)) {
            val left = breatheEndsAt - now
            if (left <= 0) overlays.hideBreathe(resume = true) else overlays.updateBreathe((left + 999) / 1000)
        }
        val paused = overlays.isShown(Overlays.BREATHE) || overlays.isShown(Overlays.INTENTION)

        // Comptage
        if (watching && !paused && reason0 == null) {
            store.addUsage(r, elapsed)
            sessionMs += elapsed
            maybeWarn(r)
            continuousMs += elapsed
            if (schedule.pauseEnabled && continuousMs >= schedule.pauseAfterMin * 60_000L) {
                continuousMs = 0
                schedule.pauseUntil = TrustedClock.nowMs(this) + schedule.pauseLengthMin * 60_000L
            }
        }

        // Blocage
        val reason = Guard.blockReason(this, store, schedule, r)
        if (reason != null) {
            overlays.hideBreathe(resume = false)
            overlays.hide(Overlays.FRICTION)
            overlays.hide(Overlays.INTENTION)
            notifier.cancel()
            cover.update(if (web) null else detector.findTab(r, root), root.packageName.toString())
            if (watching && now - lastKickOut > KICK_COOLDOWN_MS) {
                lastKickOut = now
                kickOut(r, root, reason, web)
            }
        } else {
            cover.remove()
            if (watching && !paused) notifier.show(remainingText(r)) else notifier.cancel()
        }
        return TICK_MS
    }

    private fun remainingText(r: AppRule): String {
        val min = store.remainingFor(r) / 60_000 + 1
        val base = tr("$min min restantes", "$min min left")
        val vl = schedule.videoLimit
        return if (vl >= 0) base + " · " + tr("${(vl - store.videosToday).coerceAtLeast(0)} vidéos", "${(vl - store.videosToday).coerceAtLeast(0)} videos") else base
    }

    private fun newSession() {
        continuousMs = 0; sessionMs = 0; sessionVideos = 0; frictionVideos = 0; moodAsked = false
    }

    /** Fin de session (plus de vidéos depuis quelques secondes) : question de ressenti si elle a été longue. */
    private fun endSessionIfNeeded(now: Long) {
        if (lastWatchingAt == 0L) return
        val gap = now - lastWatchingAt
        if (gap > SESSION_GAP_MS) continuousMs = 0
        if (!moodAsked && gap in 3_000L..60_000L && sessionMs >= MOOD_MIN_SESSION_MS && schedule.moodEnabled) {
            moodAsked = true
            val minutes = (sessionMs / 60_000).toInt()
            overlays.showMood(minutes) { score -> store.addMood(minutes, score) }
        }
    }

    /** Nouvelle vidéo (balayage dans le lecteur) : compteur, quota de vidéos, friction progressive. */
    private fun onSwipe(rule: AppRule) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastSwipeAt < SWIPE_DEBOUNCE_MS) return
        lastSwipeAt = now
        if (!schedule.isAppEnabled(rule) || !schedule.isActiveToday()) return
        if (Guard.blockReason(this, store, schedule, rule) != null) return
        store.addVideo(rule)
        sessionVideos++
        if (schedule.frictionEnabled && continuousMs >= schedule.frictionAfterMin * 60_000L &&
            !overlays.isShown(Overlays.BREATHE) && !overlays.isShown(Overlays.INTENTION)) {
            frictionVideos++
            val seconds = (2 + frictionVideos / 2).coerceAtMost(10)
            overlays.showFriction(seconds, sessionVideos) { performGlobalAction(GLOBAL_ACTION_BACK) }
        }
    }

    private fun idle() {
        if (!::cover.isInitialized) return
        cover.remove()
        overlays.hideBreathe(resume = false)
        overlays.hide(Overlays.FRICTION)
        overlays.hide(Overlays.INTENTION)
        notifier.cancel()
    }

    private fun kickOut(rule: AppRule, root: AccessibilityNodeInfo, msg: String, web: Boolean = false) {
        when {
            web -> {
                // Navigateur : page précédente ; si on y est toujours, retour à l'écran d'accueil.
                webKicks++
                performGlobalAction(if (webKicks >= 3) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)
            }
            rule.wholeApp -> performGlobalAction(GLOBAL_ACTION_HOME)
            else -> {
                val target = if (rule.redirectTabLabels.isNotEmpty())
                    detector.findBottomNode(root, rule.redirectTabLabels, rule.navTopToo) else null
                if (target == null || !target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }
        }
        showBlock(msg, canRequest = Edition.isFamily)
    }

    private fun showBlock(title: String, body: String? = null, canRequest: Boolean) {
        val text = body ?: if (Edition.isFamily) tr("Demande à un parent si tu as besoin de plus de temps.",
            "Ask a parent if you need more time.")
        else {
            val saved = store.savedTotalMin
            if (saved >= 60) tr("Déjà ${fmtMinutes(saved)} récupérées depuis le début. Continue comme ça.",
                "Already ${fmtMinutes(saved)} won back since you started. Keep it up.")
            else tr("Ce temps est à toi. Qu'est-ce que tu vas en faire ?", "This time is yours. What will you do with it?")
        }
        overlays.showBlock(title, text, canRequest, schedule.goodApps) { toast(it) }
    }

    // ---------- édition Famille ----------

    private var browserCache: Set<String> = emptySet()
    private var browserCacheAt = 0L

    private fun browsers(now: Long): Set<String> {
        if (now - browserCacheAt > 10 * 60_000L || browserCache.isEmpty()) {
            browserCache = runCatching { FamilyConfig.browserPackages(this) }.getOrDefault(WebRules.BROWSERS.keys)
            browserCacheAt = now
        }
        return browserCache
    }

    private fun familyKick(now: Long, action: Int, block: () -> Unit) {
        idle()
        if (now - lastKickOut > KICK_COOLDOWN_MS) {
            lastKickOut = now
            performGlobalAction(action)
            block()
        }
    }

    /** Retourne true si l'app au premier plan a été traitée (bloquée ou comptée) ici. */
    private fun familyTick(root: AccessibilityNodeInfo, now: Long, elapsed: Long): Boolean {
        val pkg = root.packageName?.toString() ?: return false
        if (pkg == packageName || pkg in IGNORED_PACKAGES) return false

        // 1. Navigateurs : navigation privée désactivée, sites bloqués
        if (pkg in browsers(now)) {
            if (detector.isPrivateBrowsing(root)) {
                familyKick(now, if (++privKicks >= 3) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK) {
                    store.logEvent(UsageStore.EV_PRIVATE)
                    toast(tr("La navigation privée est désactivée", "Private browsing is turned off"))
                }
                return true
            }
            privKicks = 0
            val url = WebRules.readUrl(root, pkg)
            if (url != null && WebRules.isBlockedSite(url, family.blockedSites, family.adultFilter)) {
                familyKick(now, GLOBAL_ACTION_BACK) {
                    store.logEvent(UsageStore.EV_SITE)
                    toast(tr("Ce site est bloqué", "This site is blocked"))
                }
                return true
            }
        }

        // 2. Couvre-feu / temps scolaire / devoirs : seules les apps autorisées restent utilisables
        family.activeRestriction()?.let { name ->
            if (pkg !in family.allowedNow()) {
                familyKick(now, GLOBAL_ACTION_HOME) {
                    store.logEvent(UsageStore.EV_RESTRICTED)
                    showBlock(name, tr("Cette app n'est pas disponible pour le moment.", "This app isn't available right now."), canRequest = false)
                }
                return true
            }
        }

        // 3. App entière ou catégorie limitée par le parent (hors limite des vidéos courtes)
        val rule = family.ruleFor(pkg) ?: return false
        if (rule.name != currentRule?.name) { cover.remove(); currentRule = rule }
        val limitMs = (family.limitForRule(rule) + store.bonusToday()) * 60_000L
        val used = store.usedToday(rule)
        if (limitMs <= 0 || used >= limitMs) {
            familyKick(now, GLOBAL_ACTION_HOME) {
                showBlock(tr("Temps écoulé", "Time's up"), tr("C'est fini pour aujourd'hui avec cette app.", "That's it for today with this app."), canRequest = true)
            }
        } else {
            store.addAppOnlyUsage(rule, elapsed)
            val m = (limitMs - used) / 60_000 + 1
            notifier.show(tr("$m min restantes", "$m min left"))
        }
        return true
    }

    private fun maybeWarn(rule: AppRule) {
        val remaining = store.remainingFor(rule)
        if (!warnedFiveMin && remaining in 1..5 * 60_000L && store.limitMinutes > 5) {
            warnedFiveMin = true
            toast(tr("5 min restantes", "5 min left"))
        }
        if (remaining > 5 * 60_000L) warnedFiveMin = false
    }

    // ---------- mode strict ----------

    /** Si une page des Paramètres mentionne ReelsGuard, on revient en arrière. */
    private fun guardSettings(root: AccessibilityNodeInfo, now: Long): Boolean {
        val pkg = root.packageName?.toString() ?: return false
        if (pkg !in SETTINGS_PACKAGES) return false
        val hit = root.findAccessibilityNodeInfosByText(getString(R.string.app_name)).any { it.isVisibleToUser }
        if (!hit) return false
        idle()
        if (now - lastKickOut > KICK_COOLDOWN_MS) {
            lastKickOut = now
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (Edition.isFamily) {
                store.logEvent(UsageStore.EV_SETTINGS)
                toast(tr("Protégé par le code parent", "Protected by the parent code"))
            } else toast(tr("Mode strict : déverrouille d'abord dans ReelsGuard", "Strict mode: unlock in ReelsGuard first"))
        }
        return true
    }

    // ---------- diagnostic ----------

    private var lastDump = 0L

    private fun reportDiagnostics(rule: AppRule, root: AccessibilityNodeInfo, watching: Boolean, now: Long) {
        if (now - lastDump < 3_000L) return
        lastDump = now
        Diagnostics.setStatus(this, rule.name, watching, detector.findTab(rule, root) != null)
        if (Diagnostics.isEnabled(this)) {
            Diagnostics.saveDump(this,
                "${rule.name} (${root.packageName}) · " + tr("vidéos courtes détectées", "short videos detected") + " : $watching · ${screenHeight}px",
                root)
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val TICK_MS = 1_000L
        private const val TICK_SLOW_MS = 5_000L
        private const val TICK_OFF_MS = 30_000L
        private const val KICK_COOLDOWN_MS = 1_500L
        private const val SWIPE_DEBOUNCE_MS = 700L
        /** Absence de vidéos courtes au-delà de laquelle un retour compte comme une nouvelle ouverture. */
        private const val ENTRY_GAP_MS = 60_000L
        /** Délai minimal entre deux écrans « Respire ». */
        private const val BREATHE_COOLDOWN_MS = 5 * 60_000L
        /** Absence au-delà de laquelle la session (pause forcée, friction) repart de zéro. */
        private const val SESSION_GAP_MS = 2 * 60_000L
        /** Session minimale avant de demander le ressenti. */
        private const val MOOD_MIN_SESSION_MS = 3 * 60_000L

        private val IGNORED_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard",
            "com.touchtype.swiftkey",
        )

        /**
         * Paramètres, gestionnaires de batterie / sécurité des constructeurs, installeurs :
         * en mode strict (ou Famille), les pages qui mentionnent ReelsGuard y sont refermées.
         */
        val SETTINGS_PACKAGES = setOf(
            "com.android.settings",
            "com.samsung.android.lool", "com.samsung.android.sm", "com.samsung.android.sm_cn",
            "com.samsung.accessibility", "com.samsung.android.packageinstaller",
            "com.miui.securitycenter", "com.miui.powerkeeper", "com.miui.permcenter", "com.xiaomi.misettings",
            "com.coloros.safecenter", "com.coloros.oppoguardelf", "com.oplus.battery", "com.oplus.safecenter",
            "com.oneplus.security", "com.huawei.systemmanager", "com.hihonor.systemmanager",
            "com.vivo.permissionmanager", "com.iqoo.secure", "com.transsion.phonemaster",
            "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
        )
    }
}
