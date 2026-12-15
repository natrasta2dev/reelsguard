package fr.codapps.reelsguard

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Toast

/**
 * Édition Famille : l'enfant demande plus de temps. Un parent accorde 15, 30 ou 60 minutes,
 * ou valide une tâche faite (temps fixé à l'avance), en tapant son code sur le téléphone.
 * Le temps bonus vaut pour la journée en cours.
 */
class RequestTimeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = Ui(this)
        val c = ui.c
        ui.applyWindow()
        val store = UsageStore(this)
        store.logEvent(UsageStore.EV_REQUEST)

        fun grant(m: Int, reason: String, task: Boolean) {
            PinDialog.require(this, reason) {
                store.addBonus(m)
                if (task) store.logEvent(UsageStore.EV_TASK)
                ParentLock.closeSession(this) // le parent n'a pas besoin de rester connecté
                RemainingWidget.update(this)
                Toast.makeText(this, tr("$m min ajoutées pour aujourd'hui", "$m min added for today"), Toast.LENGTH_SHORT).show()
                finish()
            }
        }

        val col = ui.column().apply { gravity = android.view.Gravity.CENTER }
        col.addView(ui.centered(ui.text("REELSGUARD FAMILLE", 12f, c.muted, ui.medium).apply { letterSpacing = 0.25f }))
        col.addView(ui.centered(ui.text(tr("Plus de temps ?", "More time?"), 34f, c.fg, ui.light), top = 40))
        col.addView(ui.centered(ui.text(
            tr("Montre cet écran à un parent : il choisit combien de temps t'accorder et tape son code.",
                "Show this screen to a parent: they choose how much time to give you and type their code."),
            15f, c.muted, ui.regular).apply { setLineSpacing(0f, 1.25f) }, top = 14))

        val bonus = store.bonusToday()
        if (bonus > 0) col.addView(ui.centered(ui.text(tr("Déjà accordé aujourd'hui : $bonus min", "Already granted today: $bonus min"), 13f, c.muted, ui.regular), top = 16))

        // Tâches récompensées
        val tasks = FamilyConfig(this).tasks
        if (tasks.isNotEmpty()) {
            col.addView(ui.centered(ui.section(tr("J'ai fait une tâche", "I did a task")), top = 32))
            tasks.forEach { t ->
                col.addView(ui.centered(ui.pill("${t.name}  ·  +${t.minutes} min", filled = null, textColor = c.fg) {
                    grant(t.minutes, tr("Valider : ${t.name}", "Confirm: ${t.name}"), task = true)
                }, top = 10))
            }
            col.addView(ui.centered(ui.section(tr("Ou demander", "Or ask for")), top = 28))
        }

        listOf(15, 30, 60).forEachIndexed { i, m ->
            col.addView(ui.centered(ui.pill("+ $m min", filled = if (i == 0) c.accent else null,
                textColor = if (i == 0) Color.WHITE else c.fg) {
                grant(m, tr("Accorder $m min", "Grant $m min"), task = false)
            }, top = if (i == 0) (if (tasks.isEmpty()) 40 else 12) else 12))
        }
        col.addView(ui.centered(ui.link(tr("Annuler", "Cancel")) { finish() }, top = 20))
        col.addView(ui.footer(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(40) })
        setContentView(ui.screen(col))
    }
}
