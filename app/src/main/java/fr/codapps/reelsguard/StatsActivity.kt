package fr.codapps.reelsguard

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Statistiques : 7 ou 30 jours, comparaison avec la semaine précédente, temps récupéré et ses
 * équivalences, niveau, badges, défis de la semaine, ressenti.
 */
class StatsActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var store: UsageStore
    private lateinit var schedule: Schedule
    private val c get() = ui.c
    private var range = 7

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        store = UsageStore(this)
        schedule = Schedule(this)
        ui.applyWindow()
    }

    override fun onResume() {
        super.onResume()
        store.flush()
        render()
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable().apply { cornerRadius = ui.dp(20).toFloat(); setStroke(ui.dp(1), c.line) }
        setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
    }

    private fun LinearLayout.addCard(v: LinearLayout, top: Int = 16) =
        addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(top) })

    private fun line(s: String, size: Float = 13f, color: Int = c.muted, top: Int = 6): TextView =
        ui.text(s, size, color, if (color == c.fg) ui.medium else ui.regular).apply { setLineSpacing(0f, 1.2f) }
            .also { it.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(top); gravity = Gravity.CENTER_HORIZONTAL } }

    private fun render() {
        val col = ui.column()
        col.addView(ui.centered(ui.text(tr("STATISTIQUES", "STATS"), 12f, c.muted, ui.medium).apply { letterSpacing = 0.25f }))
        col.addView(ui.centered(ui.link(tr("‹ Retour", "‹ Back")) { finish() }, top = 4))

        // Période
        val rangeRow = ui.row()
        listOf(7, 30).forEach { n ->
            val chip = ui.chip(tr("$n jours", "$n days")) { range = n; render() }
            ui.styleChip(chip, n == range)
            rangeRow.addView(chip, ui.lp(-2, -2, left = if (n == 30) 10 else 0))
        }
        col.addView(ui.centered(rangeRow, top = 20))

        val days = store.history(range).filter { !it.date.isBefore(store.installDate) }
        val chart = HistoryChart(this, c).apply { this.days = store.history(range) }
        col.addView(chart, LinearLayout.LayoutParams(-1, ui.dp(140)).apply { topMargin = ui.dp(20) })
        val total = days.sumOf { it.usedMs } / 60_000
        val avg = if (days.isEmpty()) 0 else total / days.size
        val vids = days.sumOf { it.videos }
        col.addView(line(tr("Total : ${fmtMinutes(total)} · moyenne ${fmtMinutes(avg)} / jour · $vids vidéos",
            "Total: ${fmtMinutes(total)} · average ${fmtMinutes(avg)} / day · $vids videos"), top = 12))

        // Comparaison avec la semaine précédente
        val h = store.history(14)
        val thisWeek = h.takeLast(7).sumOf { it.usedMs } / 60_000
        val lastWeek = h.take(7).filter { !it.date.isBefore(store.installDate) }.sumOf { it.usedMs } / 60_000
        if (lastWeek > 0) {
            val diff = ((thisWeek - lastWeek) * 100 / lastWeek).toInt()
            col.addView(line(
                if (diff <= 0) tr("${-diff} % de moins que la semaine d'avant", "${-diff}% less than the week before")
                else tr("$diff % de plus que la semaine d'avant", "$diff% more than the week before"),
                14f, if (diff <= 0) c.fg else c.accent, top = 8))
        }

        // Temps récupéré
        val saved = store.savedTotalMin
        val week = store.savedLastWeekMin(schedule.baselineMin)
        val rec = card()
        rec.addView(line(tr("TEMPS RÉCUPÉRÉ", "TIME WON BACK"), 12f, top = 0))
        rec.addView(line(fmtMinutes(saved), 36f, c.fg, top = 8))
        rec.addView(line(tr("dont ${fmtMinutes(week)} ces 7 derniers jours", "including ${fmtMinutes(week)} in the last 7 days")))
        equivalences(saved).takeIf { it.isNotEmpty() }?.let { rec.addView(line(it, 13f, c.fg, top = 10)) }
        rec.addView(line(tr("Par rapport à ${fmtMinutes(schedule.baselineMin.toLong())} / jour avant ReelsGuard",
            "Compared with ${fmtMinutes(schedule.baselineMin.toLong())} / day before ReelsGuard"), 11f, top = 8))
        col.addCard(rec, top = 28)

        // Niveau
        val lvl = Achievements.level(this)
        val lv = card()
        lv.addView(line(tr("NIVEAU ${lvl.level}", "LEVEL ${lvl.level}"), 12f, top = 0))
        val bar = ProgressLine(this, c).apply {
            progress = ((lvl.xp - lvl.levelStart).toFloat() / (lvl.nextLevel - lvl.levelStart).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        lv.addView(bar, LinearLayout.LayoutParams(ui.dp(220), ui.dp(6)).apply { topMargin = ui.dp(14) })
        lv.addView(line("${lvl.xp} / ${lvl.nextLevel} XP", top = 10))
        lv.addView(line(tr("1 XP par minute récupérée · 20 par jour sous la limite · 10 par Focus",
            "1 XP per minute won back · 20 per day under the limit · 10 per Focus"), 11f))
        col.addCard(lv)

        // Défis
        val ch = card()
        ch.addView(line(tr("DÉFIS DE LA SEMAINE", "THIS WEEK'S CHALLENGES"), 12f, top = 0))
        Achievements.challenges(this).forEach { cl ->
            val mark = if (cl.done) "✓" else "○"
            val prog = "${cl.progress} / ${cl.goal}"
            ch.addView(line("$mark  ${cl.title}  ·  $prog", 14f, if (cl.done) c.fg else c.muted, top = 10))
        }
        col.addCard(ch)

        // Badges
        val bd = card()
        val badges = Achievements.badges(this)
        bd.addView(line(tr("BADGES ${badges.count { it.unlocked }} / ${badges.size}", "BADGES ${badges.count { it.unlocked }} / ${badges.size}"), 12f, top = 0))
        badges.chunked(3).forEach { row ->
            val r = ui.row()
            row.forEach { b ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    alpha = if (b.unlocked) 1f else 0.3f
                    contentDescription = "${b.title}. ${b.desc}. " + if (b.unlocked) tr("Obtenu", "Earned") else tr("À obtenir", "Not earned yet")
                    setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
                }
                cell.addView(ui.text(b.icon, 28f, c.fg, ui.regular))
                cell.addView(ui.text(b.title, 12f, c.fg, ui.medium), ui.lp(-2, -2, top = 6))
                cell.addView(ui.text(b.desc, 10f, c.muted, ui.regular), ui.lp(-2, -2, top = 2))
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            bd.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        }
        col.addCard(bd)

        // Ressenti
        val moods = store.moods()
        if (moods.size >= 3) {
            val md = card()
            md.addView(line(tr("RESSENTI", "MOOD"), 12f, top = 0))
            val short = moods.filter { it.first < 10 }.map { it.second }
            val long = moods.filter { it.first >= 10 }.map { it.second }
            fun label(avg: Double) = when {
                avg >= 2.5 -> tr("plutôt bien 🙂", "mostly good 🙂")
                avg >= 1.7 -> tr("bof 😐", "meh 😐")
                else -> tr("plutôt mal 😞", "mostly bad 😞")
            }
            if (short.isNotEmpty()) md.addView(line(tr("Après moins de 10 min : ", "After less than 10 min: ") + label(short.average()), 14f, c.fg, top = 10))
            if (long.isNotEmpty()) md.addView(line(tr("Après 10 min ou plus : ", "After 10 min or more: ") + label(long.average()), 14f, c.fg))
            md.addView(line(tr("${moods.size} ressentis notés ces 30 derniers jours", "${moods.size} moods logged in the last 30 days"), 11f, top = 8))
            col.addCard(md)
        }

        val held = NotifGate.heldCount(this)
        if (held > 0) col.addView(line(tr("$held notifications mises en attente pendant les blocages", "$held notifications held during blocks"), top = 20))

        col.addView(ui.footer(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(40) })
        setContentView(ui.screen(col))
    }

    /** « soit 3 films, 1 livre, 12 km de marche ». */
    private fun equivalences(min: Long): String {
        if (min < 60) return ""
        val parts = mutableListOf<String>()
        val films = min / 110
        val books = min / 360
        val km = min * 5 / 60
        if (films >= 1) parts += tr("$films film" + (if (films > 1) "s" else ""), "$films movie" + (if (films > 1) "s" else ""))
        if (books >= 1) parts += tr("$books livre" + (if (books > 1) "s" else ""), "$books book" + (if (books > 1) "s" else ""))
        parts += tr("$km km de marche", "$km km of walking")
        return tr("soit ", "that's ") + parts.joinToString(", ")
    }
}
