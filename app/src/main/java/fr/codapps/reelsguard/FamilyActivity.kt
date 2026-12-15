package fr.codapps.reelsguard

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.time.DayOfWeek
import java.util.Date

/**
 * Espace parent (édition Famille), protégé par le code parent : résumé de la semaine, rapport,
 * temps bonus, mode devoirs, couvre-feu, temps scolaire, apps et catégories, sites, tâches
 * récompensées, parents, protection.
 */
class FamilyActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var store: UsageStore
    private lateinit var family: FamilyConfig
    private lateinit var schedule: Schedule
    private val c get() = ui.c

    private lateinit var sessionText: TextView
    private lateinit var adminButton: TextView
    private lateinit var saveButton: TextView
    private lateinit var homeworkText: TextView
    private lateinit var parentsBox: LinearLayout
    private lateinit var tasksBox: LinearLayout
    private lateinit var sitesField: EditText
    private val limitFields = mutableListOf<Pair<String, EditText>>()
    private val catFields = mutableListOf<Pair<Int, EditText>>()
    private var snapshot = emptyList<String>()
    private val allFields get() = limitFields.map { it.second } + catFields.map { it.second } + sitesField

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        store = UsageStore(this)
        family = FamilyConfig(this)
        schedule = Schedule(this)
        ui.applyWindow()
        build()
    }

    private val sessionCheck = object : Runnable {
        override fun run() {
            // Session expirée pendant que l'écran est ouvert : on le referme.
            if (!ParentLock.sessionActive(this@FamilyActivity)) finish()
            else { refreshHomework(); window.decorView.postDelayed(this, 15_000L) }
        }
    }

    override fun onResume() {
        super.onResume()
        val content = window.decorView
        if (!ParentLock.sessionActive(this)) {
            // Rien n'est visible ni modifiable tant que le code n'a pas été saisi.
            content.visibility = View.INVISIBLE
            PinDialog.require(this, tr("Espace parent", "Parent space"), onCancel = { finish() }) {
                content.visibility = View.VISIBLE; refresh(); content.postDelayed(sessionCheck, 15_000L)
            }
        } else {
            content.visibility = View.VISIBLE
            content.removeCallbacks(sessionCheck); content.postDelayed(sessionCheck, 15_000L)
        }
        refresh()
    }

    override fun onPause() {
        window.decorView.removeCallbacks(sessionCheck)
        super.onPause()
    }

    private fun section(root: LinearLayout, label: String, top: Int = 32) = root.addView(ui.centered(ui.section(label), top = top))

    private fun note(root: LinearLayout, s: String, top: Int = 8) =
        root.addView(ui.centered(ui.text(s, 12f, c.muted, ui.regular).apply { setLineSpacing(0f, 1.2f) }, top = top))

    private fun build() {
        val root = ui.column()
        root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, ui.dp(140))
        root.addView(ui.centered(ui.text(tr("ESPACE PARENT", "PARENT SPACE"), 12f, c.muted, ui.medium).apply { letterSpacing = 0.25f }))
        root.addView(ui.centered(ui.link(tr("‹ Retour", "‹ Back")) { leave() }, top = 4))
        sessionText = ui.text("", 13f, c.muted, ui.regular)
        root.addView(ui.centered(sessionText, top = 8))
        root.addView(ui.centered(ui.link(tr("Fermer la session parent", "Close the parent session")) {
            ParentLock.closeSession(this); finish()
        }))

        // ---------- résumé de la semaine ----------
        section(root, tr("Résumé de la semaine", "Weekly summary"))
        root.addView(card(buildWeekly()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // ---------- rapport ----------
        section(root, tr("Rapport · 7 derniers jours", "Report · last 7 days"))
        root.addView(card(buildReport()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })

        // ---------- temps bonus ----------
        section(root, tr("Temps en plus aujourd'hui", "Extra time today"))
        val bonusText = ui.text(bonusLabel(), 15f, c.fg, ui.medium)
        root.addView(ui.centered(bonusText, top = 10))
        val bonusRow = ui.row()
        listOf(15, 30, 60).forEachIndexed { i, m ->
            bonusRow.addView(ui.chip("+$m min") {
                store.addBonus(m); bonusText.text = bonusLabel()
            }.also { ui.styleChip(it, false) }, ui.lp(-2, -2, left = if (i > 0) 8 else 0))
        }
        root.addView(ui.centered(bonusRow, top = 10))

        // ---------- mode devoirs ----------
        section(root, tr("Mode devoirs", "Homework mode"))
        homeworkText = ui.text("", 15f, c.fg, ui.medium)
        root.addView(ui.centered(homeworkText, top = 10))
        val hwRow = ui.row()
        listOf(30, 60, 90).forEachIndexed { i, m ->
            hwRow.addView(ui.chip(fmtMinutes(m.toLong())) { family.startHomework(m); refreshHomework() }
                .also { ui.styleChip(it, false) }, ui.lp(-2, -2, left = if (i > 0) 8 else 0))
        }
        hwRow.addView(ui.chip(tr("Arrêter", "Stop")) { family.homeworkUntil = 0L; refreshHomework() }
            .also { ui.styleChip(it, false) }, ui.lp(-2, -2, left = 8))
        root.addView(ui.centered(hwRow, top = 10))
        note(root, tr("Pendant les devoirs, seules les apps essentielles et autorisées s'ouvrent.",
            "During homework, only essential and allowed apps open."))

        // ---------- plages ----------
        section(root, tr("Couvre-feu", "Curfew"))
        root.addView(periodEditor({ family.curfew }, { family.curfew = it }), LinearLayout.LayoutParams(-1, -2))
        section(root, tr("Temps scolaire", "School time"), top = 28)
        root.addView(periodEditor({ family.school }, { family.school = it }), LinearLayout.LayoutParams(-1, -2))
        note(root, tr("Pendant ces plages, seules les apps essentielles (téléphone, SMS, horloge) et les apps marquées « autorisée » s'ouvrent.",
            "During these times, only essential apps (phone, SMS, clock) and apps marked “allowed” open."), top = 10)

        // ---------- catégories ----------
        section(root, tr("Limites par catégorie", "Limits per category"))
        note(root, tr("Min/J partagées par toutes les apps de la catégorie · vide = pas de limite · 0 = bloquée.",
            "Min/day shared by every app in the category · empty = no limit · 0 = blocked."), top = 6)
        val cats = family.categoryLimits()
        FamilyConfig.categories().forEach { (cat, name) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ui.dp(6), 0, ui.dp(6))
            }
            row.addView(ui.text(name, 15f, c.fg, ui.medium).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f))
            val f = ui.numberField("Min", 15f).apply { contentDescription = tr("Limite pour $name", "Limit for $name") }
            cats[cat]?.let { f.setText("$it") }
            row.addView(f, ui.lp(ui.dp(80), -2, left = 8))
            catFields += cat to f
            root.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        // ---------- apps ----------
        section(root, tr("Apps", "Apps"))
        note(root, tr("Min/J pour l'app entière · vide = pas de limite · 0 = bloquée.\nInstagram, YouTube, TikTok… se règlent dans Réglages.",
            "Min/day for the whole app · empty = no limit · 0 = blocked.\nInstagram, YouTube, TikTok… are set in Settings."), top = 6)
        val search = ui.numberField(tr("Rechercher une app", "Search for an app"), 15f).apply {
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })

        val known = AppRules.ALL.flatMap { it.packages }.toSet()
        val apps = FamilyConfig.launchableApps(this).filter { it.first !in known }
        val limits = family.appLimits()
        val allowed = family.allowedExtra()
        val essentials = family.essentials()
        val rows = mutableListOf<Pair<String, View>>()
        apps.forEach { (pkg, name) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ui.dp(6), 0, ui.dp(6))
            }
            row.addView(ui.text(name, 15f, c.fg, ui.medium).apply { gravity = Gravity.START; maxLines = 1 },
                LinearLayout.LayoutParams(0, -2, 1f))
            if (pkg in essentials) {
                row.addView(ui.text(tr("essentielle", "essential"), 12f, c.muted, ui.regular))
            } else {
                val chip = ui.chip(tr("autorisée", "allowed")) {}
                chip.setOnClickListener {
                    val on = pkg !in family.allowedExtra()
                    family.setAllowed(pkg, on); ui.styleChip(chip, on)
                }
                ui.styleChip(chip, pkg in allowed)
                row.addView(chip, ui.lp(-2, -2, left = 8))
            }
            val f = ui.numberField("Min", 15f).apply { contentDescription = tr("Limite pour $name", "Limit for $name") }
            limits[pkg]?.let { f.setText("$it") }
            row.addView(f, ui.lp(ui.dp(80), -2, left = 8))
            limitFields += pkg to f
            list.addView(row)
            rows += name.lowercase() to row
        }
        search.addTextChangedListener(watcher {
            val q = search.text.toString().trim().lowercase()
            rows.forEach { (n, v) -> v.visibility = if (q.isEmpty() || q in n) View.VISIBLE else View.GONE }
        })

        // ---------- sites ----------
        section(root, tr("Sites", "Websites"))
        val adultChip = ui.chip("") {}
        fun renderAdult() {
            adultChip.text = tr("Filtre sites pour adultes : ", "Adult site filter: ") + if (family.adultFilter) tr("activé", "on") else tr("désactivé", "off")
            ui.styleChip(adultChip, family.adultFilter)
        }
        adultChip.setOnClickListener { family.adultFilter = !family.adultFilter; renderAdult() }
        renderAdult()
        root.addView(ui.centered(adultChip, top = 12))
        sitesField = EditText(this).apply {
            hint = tr("Sites bloqués, séparés par des virgules (ex. jeu.com, exemple.fr)", "Blocked sites, comma separated (e.g. game.com, example.org)")
            setText(family.blockedSites.joinToString(", "))
            textSize = 14f; setTextColor(c.fg); setHintTextColor(c.muted)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = GradientDrawable().apply { cornerRadius = ui.dp(14).toFloat(); setStroke(ui.dp(1), c.line) }
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        }
        root.addView(sitesField, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        note(root, tr("Bloqués dans tous les navigateurs pris en charge, sous-domaines compris.",
            "Blocked in all supported browsers, subdomains included."))

        // ---------- récompenses ----------
        section(root, tr("Tâches récompensées", "Rewarded tasks"))
        note(root, tr("L'enfant indique une tâche faite ; un parent valide avec son code et le temps est ajouté.",
            "The child reports a finished task; a parent confirms with their code and the time is added."), top = 6)
        tasksBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        root.addView(tasksBox, LinearLayout.LayoutParams(-1, -2))
        root.addView(ui.centered(ui.link(tr("+ Ajouter une tâche", "+ Add a task")) { addTask() }))
        renderTasks()

        // ---------- report du temps ----------
        section(root, tr("Report du temps non utilisé", "Carry over unused time"))
        val bankChip = ui.chip("") {}
        fun renderBank() {
            bankChip.text = if (schedule.bankEnabled) tr("Activé · ${schedule.bankPercent} % vers le week-end", "On · ${schedule.bankPercent}% to the weekend")
            else tr("Désactivé", "Off")
            ui.styleChip(bankChip, schedule.bankEnabled)
        }
        bankChip.setOnClickListener { schedule.bankEnabled = !schedule.bankEnabled; renderBank() }
        renderBank()
        root.addView(ui.centered(bankChip, top = 12))
        note(root, tr("Le temps de vidéos courtes non utilisé en semaine s'ajoute au week-end (2 h au plus).",
            "Unused short-video time during the week is added to the weekend (2 h max)."))

        // ---------- réglages des vidéos courtes ----------
        section(root, tr("Vidéos courtes et réseaux", "Short videos and social apps"))
        root.addView(ui.centered(ui.pill(tr("Réglages", "Settings"), filled = c.fg, textColor = c.bg) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }, top = 12))
        note(root, tr("Limite par jour, quota de vidéos, apps surveillées et minuteur par app, jours, horaires, pause forcée, écran « Respire ».",
            "Daily limit, video limit, watched apps and per-app timer, days, hours, forced break, “Breathe” screen."), top = 10)

        // ---------- parents ----------
        section(root, tr("Parents", "Parents"))
        parentsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        root.addView(parentsBox, LinearLayout.LayoutParams(-1, -2))
        val pRow = ui.row()
        pRow.addView(ui.link(tr("+ Ajouter un parent", "+ Add a parent")) { PinDialog.addParent(this) { renderParents() } })
        pRow.addView(ui.link(tr("Changer mon code", "Change my code")) { PinDialog.change(this) { renderParents() } })
        root.addView(ui.centered(pRow, top = 4))
        renderParents()

        // ---------- protection ----------
        section(root, tr("Protection", "Protection"))
        adminButton = ui.pill("", filled = null, textColor = c.fg) {
            if (!AdminReceiver.isActive(this)) {
                startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(this))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        tr("Empêche la désinstallation de ReelsGuard Famille sans le code parent.",
                            "Prevents uninstalling ReelsGuard Famille without the parent code.")))
            }
        }
        root.addView(ui.centered(adminButton, top = 12))
        OemTips.extraStep(this)?.let { (title, _, open) ->
            root.addView(ui.centered(ui.pill(title, filled = null, textColor = c.fg) { open() }, top = 12))
        }
        note(root, tr("Sans le code, impossible de désactiver le service, de forcer l'arrêt, d'effacer les données ou de désinstaller. " +
            "La navigation privée est bloquée dans tous les navigateurs. Les changements d'heure manuels sont ignorés.",
            "Without the code, the service can't be turned off, force-stopped, cleared or uninstalled. " +
                "Private browsing is blocked in every browser. Manual clock changes are ignored."), top = 12)

        root.addView(ui.footer(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(40) })

        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(c.bg); addView(ui.limitWidth(root), -1, -2) }
        saveButton = ui.pill(tr("Enregistrer", "Save"), filled = c.accent, textColor = Color.WHITE) { saveLimits() }.apply {
            elevation = ui.dp(8).toFloat(); visibility = View.GONE
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(c.bg)
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(saveButton, FrameLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(28)
            })
        })
        snapshot = allFields.map { it.text.toString().trim() }
        val w = watcher { updateSave() }
        allFields.forEach { it.addTextChangedListener(w) }
    }

    private fun bonusLabel() = tr("${store.bonusToday()} min accordées", "${store.bonusToday()} min granted")

    private fun watcher(f: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        override fun afterTextChanged(s: Editable?) = f()
    }

    private fun isDirty() = allFields.map { it.text.toString().trim() } != snapshot
    private fun updateSave() { saveButton.visibility = if (isDirty()) View.VISIBLE else View.GONE }

    private fun saveLimits() {
        if (!ParentLock.sessionActive(this)) { PinDialog.require(this) { saveLimits() }; return }
        limitFields.forEach { (pkg, f) -> family.setAppLimit(pkg, f.text.toString().trim().toIntOrNull() ?: -1) }
        catFields.forEach { (cat, f) -> family.setCategoryLimit(cat, f.text.toString().trim().toIntOrNull() ?: -1) }
        family.blockedSites = sitesField.text.toString().split(',', '\n', ' ', ';')
        sitesField.setText(family.blockedSites.joinToString(", "))
        snapshot = allFields.map { it.text.toString().trim() }
        updateSave()
        Toast.makeText(this, tr("Enregistré", "Saved"), Toast.LENGTH_SHORT).show()
    }

    private fun leave() {
        if (isDirty()) saveLimits()
        finish()
    }

    @Deprecated("Retour : enregistre les limites modifiées")
    override fun onBackPressed() = leave()

    private fun refresh() {
        if (!::sessionText.isInitialized) return
        sessionText.text = if (ParentLock.sessionActive(this)) {
            val who = ParentLock.names(this).getOrNull(ParentLock.sessionParent(this))
            tr("Session parent", "Parent session") + (who?.let { " ($it)" } ?: "") + tr(" jusqu'à ", " until ") +
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ParentLock.sessionUntil(this)))
        } else tr("Code parent requis", "Parent code required")
        val on = AdminReceiver.isActive(this)
        adminButton.text = if (on) tr("● Anti-désinstallation active", "● Uninstall protection on") else tr("Activer l'anti-désinstallation", "Turn on uninstall protection")
        adminButton.setTextColor(if (on) c.muted else Color.WHITE)
        (adminButton.background as GradientDrawable).apply {
            if (on) { setColor(Color.TRANSPARENT); setStroke(ui.dp(1), c.line) } else { setColor(c.accent); setStroke(0, Color.TRANSPARENT) }
        }
        refreshHomework()
    }

    private fun refreshHomework() {
        if (!::homeworkText.isInitialized) return
        val left = family.homeworkLeftMs()
        homeworkText.text = if (left > 0) tr("En cours · encore ${left / 60_000 + 1} min", "On · ${left / 60_000 + 1} min left")
        else tr("Désactivé", "Off")
        homeworkText.setTextColor(if (left > 0) c.accent else c.muted)
    }

    // ---------- parents ----------

    private fun renderParents() {
        parentsBox.removeAllViews()
        val names = ParentLock.names(this)
        names.forEachIndexed { i, name ->
            val r = ui.row()
            r.addView(ui.text(name + if (i == ParentLock.sessionParent(this)) tr("  (toi)", "  (you)") else "", 15f, c.fg, ui.medium))
            if (names.size > 1) r.addView(ui.text("✕", 15f, c.muted, ui.regular).apply {
                contentDescription = tr("Retirer $name", "Remove $name")
                setPadding(ui.dp(14), ui.dp(10), ui.dp(6), ui.dp(10))
                setOnClickListener {
                    AlertDialog.Builder(this@FamilyActivity)
                        .setTitle(tr("Retirer $name ?", "Remove $name?"))
                        .setMessage(tr("Son code ne fonctionnera plus.", "Their code will stop working."))
                        .setPositiveButton(tr("Retirer", "Remove")) { _, _ ->
                            ParentLock.removeParent(this@FamilyActivity, i)
                            if (!ParentLock.sessionActive(this@FamilyActivity)) finish() else renderParents()
                        }
                        .setNegativeButton(tr("Annuler", "Cancel"), null)
                        .show()
                }
            })
            parentsBox.addView(ui.centered(r, top = 8))
        }
    }

    // ---------- tâches ----------

    private fun renderTasks() {
        tasksBox.removeAllViews()
        val tasks = family.tasks
        if (tasks.isEmpty()) {
            tasksBox.addView(ui.centered(ui.text(tr("Aucune tâche", "No tasks"), 14f, c.muted, ui.regular), top = 10))
            return
        }
        tasks.forEachIndexed { i, t ->
            val r = ui.row()
            r.addView(ui.text("${t.name}  ·  +${t.minutes} min", 15f, c.fg, ui.medium))
            r.addView(ui.text("✕", 15f, c.muted, ui.regular).apply {
                contentDescription = tr("Supprimer ${t.name}", "Delete ${t.name}")
                setPadding(ui.dp(14), ui.dp(10), ui.dp(6), ui.dp(10))
                setOnClickListener { family.tasks = family.tasks.filterIndexed { j, _ -> j != i }; renderTasks() }
            })
            tasksBox.addView(ui.centered(r, top = 8))
        }
    }

    private fun addTask() {
        val name = EditText(this).apply { hint = tr("Ex. Ranger sa chambre", "E.g. Tidy the bedroom"); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        val minutes = EditText(this).apply { hint = tr("Minutes gagnées", "Minutes earned"); inputType = InputType.TYPE_CLASS_NUMBER }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0)
            addView(name); addView(minutes)
        }
        AlertDialog.Builder(this)
            .setTitle(tr("Nouvelle tâche", "New task"))
            .setView(box)
            .setPositiveButton(tr("Ajouter", "Add")) { _, _ ->
                val n = name.text.toString().trim()
                val m = minutes.text.toString().toIntOrNull()
                if (n.isNotEmpty() && m != null && m > 0) {
                    family.tasks = family.tasks + FamilyConfig.Task(n, m)
                    renderTasks()
                }
            }
            .setNegativeButton(tr("Annuler", "Cancel"), null)
            .show()
    }

    // ---------- briques ----------

    private fun card(v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { cornerRadius = ui.dp(20).toFloat(); setStroke(ui.dp(1), c.line) }
        setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
        addView(v)
    }

    private fun appLabel(rule: AppRule, labels: Map<String, String>): String = when {
        rule.name.startsWith("cat:") -> FamilyConfig.categories().firstOrNull { "cat:${it.first}" == rule.name }?.second ?: rule.name
        else -> labels[rule.packages.first()] ?: rule.packages.first()
    }

    /** Règles « app entière » et « catégorie » configurées, pour le rapport. */
    private fun customRules(): List<AppRule> =
        family.appLimits().keys.mapNotNull { family.ruleFor(it) } +
            family.categoryLimits().keys.map { cat ->
                AppRule(name = "cat:$cat", packages = setOf("cat:$cat"), tabIds = emptyList(), tabLabels = emptyList(), viewerIds = emptyList(), wholeApp = true)
            }

    private fun buildWeekly(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val today = store.today()
        val monday = today.with(DayOfWeek.MONDAY)
        val h = store.history(14)
        fun total(days: List<UsageStore.Day>) = days.sumOf { it.usedMs } / 60_000
        val thisWeek = h.filter { !it.date.isBefore(monday) }
        val lastWeek = h.filter { it.date.isBefore(monday) && !it.date.isBefore(monday.minusDays(7)) }
        val tw = total(thisWeek); val lw = total(lastWeek)
        val labels = FamilyConfig.launchableApps(this).toMap()
        val rules = MainActivity.APPS.map { it.first to it.second } + customRules().map { it to appLabel(it, labels) }
        val top = rules.map { (r, n) -> n to thisWeek.sumOf { d -> store.usedOn(d.date, r) } }
            .filter { it.second >= 60_000 }.sortedByDescending { it.second }.take(3)
        fun ev(t: String) = thisWeek.sumOf { store.eventsOn(it.date, t) }
        val lines = mutableListOf(
            tr("Vidéos courtes cette semaine : ${fmtMinutes(tw)}", "Short videos this week: ${fmtMinutes(tw)}") +
                if (lw > 0) tr(" (semaine dernière : ${fmtMinutes(lw)})", " (last week: ${fmtMinutes(lw)})") else "",
            tr("Jours sous la limite : ", "Days under the limit: ") +
                thisWeek.count { it.date.isBefore(today) && it.usedMs < it.limitMin * 60_000L } + " / " + thisWeek.count { it.date.isBefore(today) },
        )
        if (top.isNotEmpty()) lines += tr("Le plus utilisé : ", "Most used: ") + top.joinToString(", ") { "${it.first} ${fmtMinutes(it.second / 60_000)}" }
        val alerts = ev(UsageStore.EV_SETTINGS) + ev(UsageStore.EV_PRIVATE) + ev(UsageStore.EV_SITE) + ev(UsageStore.EV_CLOCK) + ev(UsageStore.EV_PIN_FAIL)
        lines += if (alerts == 0) tr("Aucune tentative de contournement", "No attempts to get around the rules")
        else tr("$alerts tentatives de contournement (détail ci-dessous)", "$alerts attempts to get around the rules (details below)")
        col.addView(ui.text(lines.joinToString("\n"), 14f, c.fg, ui.regular).apply {
            gravity = Gravity.START; setLineSpacing(0f, 1.35f)
        })
        return col
    }

    private fun buildReport(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val today = store.today()
        val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
        val short = MainActivity.APPS
        val custom = customRules()
        val labels = FamilyConfig.launchableApps(this).toMap()
        days.forEach { d ->
            val parts = (short.map { (r, n) -> n to store.usedOn(d, r) } +
                custom.map { r -> appLabel(r, labels) to store.usedOn(d, r) })
                .filter { it.second >= 60_000 }.sortedByDescending { it.second }
            val total = parts.sumOf { it.second } / 60_000
            val vids = store.videosOn(d)
            val line = "${I18n.dayShort[d.dayOfWeek.value - 1]}  ·  $total min" + (if (vids > 0) tr("  ·  $vids vidéos", "  ·  $vids videos") else "") +
                if (parts.isEmpty()) "" else "\n" + parts.take(4).joinToString("  ·  ") { "${it.first} ${it.second / 60_000}" }
            col.addView(ui.text(line, 13f, if (d == today) c.fg else c.muted, ui.regular).apply {
                gravity = Gravity.START; setLineSpacing(0f, 1.2f); setPadding(0, 0, 0, ui.dp(10))
            })
        }
        fun ev(t: String) = days.sumOf { store.eventsOn(it, t) }
        val events = listOf(
            tr("Pages protégées refermées", "Protected pages closed") to ev(UsageStore.EV_SETTINGS),
            tr("Navigation privée bloquée", "Private browsing blocked") to ev(UsageStore.EV_PRIVATE),
            tr("Sites bloqués", "Sites blocked") to ev(UsageStore.EV_SITE),
            tr("Apps bloquées (couvre-feu / école / devoirs)", "Apps blocked (curfew / school / homework)") to ev(UsageStore.EV_RESTRICTED),
            tr("Heure modifiée à la main", "Clock changed manually") to ev(UsageStore.EV_CLOCK),
            tr("Demandes de temps", "Time requests") to ev(UsageStore.EV_REQUEST),
            tr("Tâches validées", "Tasks confirmed") to ev(UsageStore.EV_TASK),
            tr("Codes parent erronés", "Wrong parent codes") to ev(UsageStore.EV_PIN_FAIL),
        )
        col.addView(ui.text(events.joinToString("\n") { "${it.first} : ${it.second}" }, 13f, c.fg, ui.regular).apply {
            gravity = Gravity.START; setLineSpacing(0f, 1.3f); setPadding(0, ui.dp(6), 0, 0)
        })
        return col
    }

    private fun periodEditor(get: () -> FamilyConfig.Period, set: (FamilyConfig.Period) -> Unit): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val onChip = ui.chip("") {}
        val times = ui.row()
        val start = ui.chip("") {}
        val end = ui.chip("") {}
        val days = ui.row()
        val dayChips = I18n.dayLetters.mapIndexed { i, l ->
            ui.chip(l, round = true) {}.also {
                it.contentDescription = I18n.dayNames[i]
                days.addView(it, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)).apply { if (i > 0) leftMargin = ui.dp(4) })
            }
        }
        fun render() {
            val p = get()
            onChip.text = if (p.enabled) tr("Activé", "On") else tr("Désactivé", "Off"); ui.styleChip(onChip, p.enabled)
            start.text = Schedule.fmt(p.start); end.text = Schedule.fmt(p.end)
            ui.styleChip(start, true); ui.styleChip(end, true)
            dayChips.forEachIndexed { i, ch -> ui.styleChip(ch, (i + 1) in p.days) }
        }
        onChip.setOnClickListener { set(get().copy(enabled = !get().enabled)); render() }
        fun pick(isStart: Boolean) {
            val p = get(); val v = if (isStart) p.start else p.end
            TimePickerDialog(this, { _, h, m ->
                set(if (isStart) get().copy(start = h * 60 + m) else get().copy(end = h * 60 + m)); render()
            }, v / 60, v % 60, true).show()
        }
        start.setOnClickListener { pick(true) }
        end.setOnClickListener { pick(false) }
        dayChips.forEachIndexed { i, ch -> ch.setOnClickListener {
            val d = get().days.toMutableSet(); if (!d.add(i + 1)) d.remove(i + 1); set(get().copy(days = d)); render()
        } }
        times.addView(start)
        times.addView(ui.text("→", 15f, c.muted, ui.regular), ui.lp(-2, -2, left = 10))
        times.addView(end, ui.lp(-2, -2, left = 10))
        col.addView(ui.centered(onChip, top = 10))
        col.addView(ui.centered(times, top = 10))
        col.addView(ui.centered(days, top = 10))
        render()
        return col
    }
}
