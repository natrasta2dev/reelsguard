package fr.codapps.reelsguard

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Accueil au premier lancement (édition perso), en 3 écrans :
 * temps passé aujourd'hui sur ces apps, objectif par jour, apps à surveiller.
 */
class OnboardingActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var schedule: Schedule
    private lateinit var store: UsageStore
    private val c get() = ui.c
    private var step = 0
    private var baseline = 120
    private var goal = 30

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        schedule = Schedule(this)
        store = UsageStore(this)
        ui.applyWindow()
        render()
    }

    @Deprecated("Gestion simple du retour, compatible toutes versions")
    override fun onBackPressed() {
        if (step > 0) { step--; render() } else moveTaskToBack(true)
    }

    private fun render() {
        val col = ui.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(ui.centered(ui.text("REELSGUARD", 12f, c.muted, ui.medium).apply { letterSpacing = 0.25f }))
        col.addView(ui.centered(ui.text("${step + 1} / 3", 12f, c.muted, ui.regular), top = 8))
        when (step) {
            0 -> stepBaseline(col)
            1 -> stepGoal(col)
            else -> stepApps(col)
        }
        setContentView(ui.screen(col))
    }

    private fun title(col: LinearLayout, t: String, sub: String) {
        col.addView(ui.centered(ui.text(t, 30f, c.fg, ui.light).apply { setLineSpacing(0f, 1.15f) }, top = 40))
        col.addView(ui.centered(ui.text(sub, 14f, c.muted, ui.regular).apply { setLineSpacing(0f, 1.25f) }, top = 14))
    }

    /** Grille de puces à choix unique. */
    private fun choices(col: LinearLayout, values: List<Int>, selected: Int, label: (Int) -> String, onPick: (Int) -> Unit) {
        val chips = mutableListOf<Pair<Int, TextView>>()
        values.chunked(3).forEach { row ->
            val r = ui.row()
            row.forEach { v ->
                val chip = ui.chip(label(v)) {
                    onPick(v)
                    chips.forEach { (cv, ch) -> ui.styleChip(ch, cv == v) }
                }
                ui.styleChip(chip, v == selected)
                chips += v to chip
                r.addView(chip, LinearLayout.LayoutParams(ui.dp(96), -2).apply { setMargins(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5)) })
            }
            col.addView(ui.centered(r, top = 4))
        }
    }

    private fun next(col: LinearLayout, label: String, onClick: () -> Unit) {
        col.addView(ui.centered(ui.pill(label, filled = c.accent, textColor = 0xFFFFFFFF.toInt()) { onClick() }, top = 40))
    }

    private fun stepBaseline(col: LinearLayout) {
        title(col, tr("Bienvenue", "Welcome"),
            tr("Combien de temps passes-tu par jour sur les vidéos courtes et les réseaux, à peu près ?",
                "Roughly how much time do you spend on short videos and social apps per day?"))
        choices(col, listOf(30, 60, 90, 120, 180, 240), baseline, { if (it >= 240) "4 h +" else fmtMinutes(it.toLong()) }) { baseline = it }
        col.addView(ui.centered(ui.text(tr("Pas besoin d'être précis : ça sert à calculer le temps que tu vas récupérer.",
            "No need to be exact: it's used to work out the time you'll win back."), 12f, c.muted, ui.regular), top = 16))
        next(col, tr("Suivant", "Next")) { step = 1; render() }
    }

    private fun stepGoal(col: LinearLayout) {
        title(col, tr("Ton objectif", "Your goal"),
            tr("Combien de minutes par jour au maximum ?", "How many minutes per day at most?"))
        choices(col, listOf(10, 15, 30, 45, 60, 90), goal, { "$it min" }) { goal = it }
        val saved = ((baseline - goal).coerceAtLeast(0) * 365L) / 60
        col.addView(ui.centered(ui.text(
            if (saved > 0) tr("Soit environ $saved heures récupérées par an.", "That's about $saved hours won back per year.")
            else tr("Tu pourras changer ce chiffre à tout moment.", "You can change this at any time."),
            13f, c.fg, ui.medium), top = 18))
        next(col, tr("Suivant", "Next")) { step = 2; render() }
    }

    private fun stepApps(col: LinearLayout) {
        title(col, tr("Les apps à surveiller", "Apps to watch"),
            tr("Seules les vidéos courtes sont comptées (Reels, Shorts, fil TikTok…), le reste de l'app reste libre.",
                "Only short videos are counted (Reels, Shorts, TikTok feed…), the rest of the app stays free."))
        val chips = mutableListOf<Pair<AppRule, TextView>>()
        MainActivity.APPS.chunked(2).forEach { row ->
            val r = ui.row()
            row.forEach { (rule, name) ->
                val chip = ui.chip(name) {
                    schedule.setAppEnabled(rule, !schedule.isAppEnabled(rule))
                    chips.forEach { (rr, ch) -> ui.styleChip(ch, schedule.isAppEnabled(rr)) }
                }
                ui.styleChip(chip, schedule.isAppEnabled(rule))
                chips += rule to chip
                r.addView(chip, LinearLayout.LayoutParams(ui.dp(130), -2).apply { setMargins(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5)) })
            }
            col.addView(ui.centered(r, top = 4))
        }
        next(col, tr("C'est parti", "Let's go")) {
            schedule.baselineMin = baseline
            store.setInitialLimit(goal)
            schedule.onboarded = true
            finish()
        }
    }
}
