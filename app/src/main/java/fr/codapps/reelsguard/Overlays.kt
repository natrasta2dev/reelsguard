package fr.codapps.reelsguard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Écrans affichés par-dessus les apps par le service d'accessibilité :
 * « Respire », écran de blocage (avec alternatives), friction, intention du jour, ressenti.
 * Aucun ne demande d'autorisation supplémentaire (fenêtres d'accessibilité).
 */
class Overlays(private val svc: AccessibilityService, private val handler: Handler) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val d get() = svc.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private val dark = 0xF20E0E0E.toInt()
    private val fg = 0xFFF2F2F2.toInt()
    private val muted = 0xFF8A8A8A.toInt()
    private val accent = 0xFFFF5A36.toInt()

    private val views = HashMap<String, View>()

    fun isShown(key: String) = views.containsKey(key)

    // ---------- briques ----------

    private fun t(s: String, size: Float, color: Int, face: String = "sans-serif") = TextView(svc).apply {
        text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER
        typeface = Typeface.create(face, Typeface.NORMAL); includeFontPadding = false
    }

    private fun btn(label: String, bg: Int, fgc: Int, onClick: () -> Unit) = t(label, 16f, fgc, "sans-serif-medium").apply {
        background = GradientDrawable().apply { setColor(bg); cornerRadius = 28 * d }
        setPadding(dp(28), dp(14), dp(28), dp(14))
        minWidth = dp(48); minHeight = dp(48)
        contentDescription = label
        setOnClickListener { onClick() }
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(top) }

    private fun column() = LinearLayout(svc).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(dark)
        isClickable = true // absorbe les appuis
        setPadding(dp(32), 0, dp(32), 0)
    }

    private fun fullParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    )

    private fun add(key: String, v: View, params: WindowManager.LayoutParams = fullParams()): Boolean {
        hide(key)
        return runCatching { wm.addView(v, params) }.map { views[key] = v; true }.getOrDefault(false)
    }

    fun hide(key: String) {
        views.remove(key)?.let { runCatching { wm.removeView(it) } }
    }

    fun hideAll() = views.keys.toList().forEach { hide(it) }

    fun mediaKey(code: Int) {
        val am = svc.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    // ---------- « Respire » ----------

    private var breatheCount: TextView? = null

    fun showBreathe(seconds: Int, onQuit: () -> Unit) {
        mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        val col = column()
        col.addView(t(tr("Respire", "Breathe"), 32f, fg, "sans-serif-light"))
        val count = t("$seconds", 72f, fg, "sans-serif-light").apply { setPadding(0, dp(24), 0, dp(24)) }
        col.addView(count)
        col.addView(t(tr("Tu veux vraiment regarder ?", "Do you really want to watch?"), 15f, muted))
        col.addView(btn(tr("Quitter", "Leave"), fg, 0xFF111111.toInt()) { hideBreathe(false); onQuit() }, lp(40))
        if (add(BREATHE, col)) breatheCount = count
    }

    fun updateBreathe(secondsLeft: Long) { breatheCount?.text = "$secondsLeft" }

    fun hideBreathe(resume: Boolean) {
        if (!isShown(BREATHE)) return
        hide(BREATHE); breatheCount = null
        if (resume) mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    // ---------- friction progressive ----------

    /** Ralentit le passage à la vidéo suivante : un court écran à attendre avant de continuer. */
    fun showFriction(seconds: Int, videosThisSession: Int, onLeave: () -> Unit) {
        if (isShown(FRICTION)) return
        mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        val col = column()
        col.addView(t(tr("Encore une ?", "One more?"), 28f, fg, "sans-serif-light"))
        col.addView(t(tr("$videosThisSession vidéos d'affilée", "$videosThisSession videos in a row"), 15f, muted), lp(12))
        val count = t("$seconds", 56f, fg, "sans-serif-light")
        col.addView(count, lp(24))
        col.addView(btn(tr("J'arrête là", "I'll stop here"), accent, 0xFFFFFFFF.toInt()) { hide(FRICTION); onLeave() }, lp(32))
        if (!add(FRICTION, col)) return
        val endsAt = SystemClock.elapsedRealtime() + seconds * 1000L
        val step = object : Runnable {
            override fun run() {
                if (!isShown(FRICTION)) return
                val left = endsAt - SystemClock.elapsedRealtime()
                if (left <= 0) { hide(FRICTION); mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); return }
                count.text = "${(left + 999) / 1000}"
                handler.postDelayed(this, 250)
            }
        }
        handler.post(step)
    }

    // ---------- intention du matin ----------

    fun showIntention(onPick: (minutes: Int) -> Unit) {
        if (isShown(INTENTION)) return
        mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        val col = column()
        col.addView(t(tr("Aujourd'hui", "Today"), 15f, muted))
        col.addView(t(tr("Combien de temps tu veux y passer ?", "How much time do you want to spend here?"), 24f, fg, "sans-serif-light")
            .apply { setLineSpacing(0f, 1.2f) }, lp(10))
        val grid = LinearLayout(svc).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        listOf(listOf(5, 15), listOf(30, 60)).forEach { row ->
            val r = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            row.forEach { m ->
                r.addView(btn(fmtMinutes(m.toLong()), fg, 0xFF111111.toInt()) { hide(INTENTION); onPick(m) },
                    LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
            }
            grid.addView(r)
        }
        col.addView(grid, lp(28))
        col.addView(t(tr("Comme d'habitude", "As usual"), 15f, muted).apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { hide(INTENTION); onPick(-1) }
        }, lp(16))
        add(INTENTION, col)
    }

    // ---------- ressenti ----------

    /** Petite carte en bas de l'écran : « Comment tu te sens ? », fermée seule après 15 s. */
    fun showMood(minutes: Int, onPick: (score: Int) -> Unit) {
        if (isShown(MOOD)) return
        val card = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(dark); cornerRadius = 24 * d }
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        card.addView(t(tr("$minutes min de vidéos. Comment tu te sens ?", "$minutes min of videos. How do you feel?"), 15f, fg))
        val r = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(1 to "😞", 2 to "😐", 3 to "🙂").forEach { (score, emoji) ->
            r.addView(t(emoji, 32f, fg).apply {
                setPadding(dp(18), dp(8), dp(18), dp(8))
                contentDescription = when (score) { 1 -> tr("Mal", "Bad"); 2 -> tr("Bof", "Meh"); else -> tr("Bien", "Good") }
                setOnClickListener { hide(MOOD); onPick(score) }
            })
        }
        card.addView(r, lp(8))
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM; y = dp(96); horizontalMargin = 0.04f }
        if (add(MOOD, card, params)) handler.postDelayed({ hide(MOOD) }, 15_000L)
    }

    // ---------- écran de blocage ----------

    private var blockShownAt = 0L

    /**
     * Écran affiché quand une app est bloquée : raison, alternatives (bonnes apps choisies,
     * idée d'activité), et dans l'édition Famille, bouton pour demander du temps.
     */
    fun showBlock(title: String, body: String, canRequest: Boolean, goodApps: List<String>, onToast: (String) -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (isShown(BLOCK) || now - blockShownAt < 15_000L) { onToast(title); return }
        blockShownAt = now
        val col = column()
        col.addView(t("⏳", 52f, fg))
        col.addView(t(title, 28f, fg, "sans-serif-medium"), lp(18))
        col.addView(t(body, 16f, muted).apply { setLineSpacing(0f, 1.25f) }, lp(12))

        val pm = svc.packageManager
        val apps = goodApps.mapNotNull { p ->
            val launch = pm.getLaunchIntentForPackage(p) ?: return@mapNotNull null
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrNull() ?: return@mapNotNull null
            label to launch
        }
        if (apps.isNotEmpty()) {
            col.addView(t(tr("Plutôt :", "Instead:"), 13f, muted), lp(28))
            apps.forEach { (label, intent) ->
                col.addView(btn(label, 0xFF2A2A2A.toInt(), fg) {
                    hide(BLOCK)
                    runCatching { svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, lp(8))
            }
        } else {
            col.addView(t(tr("Idée : ", "Idea: ") + suggestion(), 14f, muted), lp(28))
        }
        if (canRequest) {
            col.addView(btn(tr("Demander plus de temps", "Ask for more time"), accent, 0xFFFFFFFF.toInt()) {
                hide(BLOCK)
                svc.startActivity(Intent(svc, RequestTimeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, lp(28))
        }
        col.addView(btn("OK", fg, 0xFF111111.toInt()) { hide(BLOCK) }, lp(14))
        if (add(BLOCK, col)) handler.postDelayed({ hide(BLOCK) }, 12_000L)
    }

    companion object {
        const val BREATHE = "breathe"
        const val FRICTION = "friction"
        const val INTENTION = "intention"
        const val MOOD = "mood"
        const val BLOCK = "block"

        private val SUGGESTIONS = listOf(
            "bois un grand verre d'eau" to "drink a big glass of water",
            "marche 5 minutes" to "walk for 5 minutes",
            "envoie un message à quelqu'un que tu aimes bien" to "text someone you like",
            "lis 5 pages d'un livre" to "read 5 pages of a book",
            "fais 10 pompes" to "do 10 push-ups",
            "range un coin de ta pièce" to "tidy up a corner of your room",
            "respire lentement pendant une minute" to "breathe slowly for a minute",
            "sors prendre l'air" to "step outside for some fresh air",
        )

        fun suggestion(): String = SUGGESTIONS.random().let { tr(it.first, it.second) }
    }
}
