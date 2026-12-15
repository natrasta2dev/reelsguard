package fr.codapps.reelsguard

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/**
 * Tous les réglages. Les puces s'appliquent tout de suite ; les nombres avec le bouton
 * « Enregistrer », fixé en bas de l'écran et visible seulement quand un nombre a été modifié.
 * En mode strict, tout est verrouillé jusqu'à un déverrouillage (2 min d'attente ou code de
 * l'ami garant). Dans l'édition Famille, le code parent remplace le mode strict.
 */
class SettingsActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var store: UsageStore
    private lateinit var schedule: Schedule
    private val c get() = ui.c

    private lateinit var content: LinearLayout
    private lateinit var lockText: TextView
    private lateinit var lockButton: TextView

    private lateinit var weekdayField: EditText
    private lateinit var weekendField: EditText
    private lateinit var limitNote: TextView
    private lateinit var videoField: EditText
    private val quotaFields = mutableListOf<Pair<AppRule, EditText>>()
    private val appChips = mutableListOf<Pair<AppRule, TextView>>()
    private val dayChips = mutableListOf<Pair<Int, TextView>>()
    private lateinit var windowsBox: LinearLayout
    private lateinit var pauseAfterField: EditText
    private lateinit var pauseLenField: EditText
    private lateinit var delayField: EditText
    private lateinit var frictionField: EditText
    private lateinit var bankField: EditText
    private lateinit var baselineField: EditText
    private lateinit var goodAppsText: TextView
    private lateinit var notifNote: TextView

    /** Puces Activé / Désactivé : (puce, lecture de l'état). */
    private val toggles = mutableListOf<Pair<TextView, () -> Boolean>>()

    private var wasLocked: Boolean? = null
    private lateinit var saveButton: TextView
    /** Valeurs des champs au dernier chargement, pour savoir si quelque chose a changé. */
    private var snapshot: List<String> = emptyList()
    private val fields
        get() = listOf(weekdayField, weekendField, videoField, pauseAfterField, pauseLenField, delayField,
            frictionField, bankField, baselineField) + quotaFields.map { it.second }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshLock()
            handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        store = UsageStore(this)
        schedule = Schedule(this)
        ui.applyWindow()

        val root = ui.column()

        // En-tête
        root.addView(ui.centered(ui.text(tr("RÉGLAGES", "SETTINGS"), 12f, c.muted, ui.medium).apply { letterSpacing = 0.25f }))
        root.addView(ui.centered(ui.link(tr("‹ Retour", "‹ Back")) { leave() }, top = 4))

        // Verrou du mode strict
        lockText = ui.text("", 13f, c.muted, ui.regular)
        root.addView(ui.centered(lockText, top = 16))
        lockButton = ui.pill("", filled = c.accent, textColor = 0xFFFFFFFF.toInt()) {
            when {
                Edition.isFamily -> PinDialog.require(this, tr("Modifier les réglages", "Change settings")) { wasLocked = null; refreshLock() }
                schedule.friendMode && ParentLock.hasPin(this) -> PinDialog.require(this) { wasLocked = null; refreshLock() }
                else -> { schedule.requestUnlock(); refreshLock() }
            }
        }
        root.addView(ui.centered(lockButton, top = 12))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(content, LinearLayout.LayoutParams(-1, -2))
        buildContent()
        // Pied de page hors du bloc verrouillable : les mentions légales restent accessibles.
        root.addView(ui.footer(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(48) })

        // Espace pour que le bouton fixe ne cache pas le bas de la page
        root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, ui.dp(140))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(c.bg)
            addView(ui.limitWidth(root), -1, -2)
        }
        saveButton = ui.pill(tr("Enregistrer les modifications", "Save changes"), filled = c.accent, textColor = 0xFFFFFFFF.toInt()) { save() }.apply {
            elevation = ui.dp(8).toFloat()
            visibility = View.GONE
        }
        val frame = FrameLayout(this).apply {
            setBackgroundColor(c.bg)
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(saveButton, FrameLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = ui.dp(28)
            })
        }
        setContentView(frame)
        loadFields()
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateSaveButton()
        }
        fields.forEach { it.addTextChangedListener(watcher) }
    }

    private fun isDirty() = fields.map { it.text.toString().trim() } != snapshot

    private fun updateSaveButton() {
        saveButton.visibility = if (isDirty() && !schedule.isLocked()) View.VISIBLE else View.GONE
    }

    /** Quitter : si des nombres ont été modifiés sans être enregistrés, on demande. */
    private fun leave() {
        if (!isDirty() || schedule.isLocked()) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle(tr("Modifications non enregistrées", "Unsaved changes"))
            .setMessage(tr("Enregistrer avant de quitter ?", "Save before leaving?"))
            .setPositiveButton(tr("Enregistrer", "Save")) { _, _ -> if (save()) finish() }
            .setNegativeButton(tr("Ignorer", "Discard")) { _, _ -> finish() }
            .setNeutralButton(tr("Annuler", "Cancel"), null)
            .show()
    }

    @Deprecated("Gestion simple du retour, compatible toutes versions")
    override fun onBackPressed() = leave()

    override fun onResume() {
        super.onResume()
        // Mise à jour obligatoire : retour à l'accueil, qui affiche l'écran de mise à jour.
        if (UpdateChecker.isUpdateRequired(this)) { finish(); return }
        // Édition Famille : réglages ouverts uniquement depuis l'espace parent, pendant la session parent.
        if (Edition.isFamily && ParentLock.isSetUp(this) && !ParentLock.sessionActive(this)) { finish(); return }
        wasLocked = null
        handler.post(ticker)
        refreshChips()
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    // ---------- construction ----------

    private fun note(s: String, top: Int = 6) =
        ui.centered(ui.text(s, 12f, c.muted, ui.regular).apply { setLineSpacing(0f, 1.2f) }, top = top)

    private fun section(label: String, top: Int = 32) = ui.centered(ui.section(label), top = top)

    /** Puce Activé / Désactivé. */
    private fun toggle(get: () -> Boolean, set: (Boolean) -> Unit): TextView {
        val chip = ui.chip("") { set(!get()); refreshChips() }
        toggles += chip to get
        return chip
    }

    /** Ligne « texte [champ] texte ». */
    private fun inlineField(before: String, field: EditText, after: String) = ui.row().apply {
        addView(ui.text(before, 13f, c.muted, ui.regular))
        addView(field, ui.lp(ui.dp(72), -2, left = 8))
        if (after.isNotEmpty()) addView(ui.text(after, 13f, c.muted, ui.regular), ui.lp(-2, -2, left = 8))
    }

    private fun buildContent() {
        // Limites
        content.addView(section(tr("Limite par jour", "Daily limit")))
        val limits = ui.row()
        weekdayField = ui.numberField("Min", 22f)
        weekendField = ui.numberField(tr("= semaine", "= weekdays"), 22f)
        limits.addView(labeled(tr("Min/J la semaine", "Min/day weekdays"), weekdayField))
        limits.addView(labeled(tr("Min/J le week-end", "Min/day weekend"), weekendField), ui.lp(-2, -2, left = 16))
        content.addView(ui.centered(limits, top = 12))
        limitNote = ui.text("", 12f, c.muted, ui.regular)
        content.addView(ui.centered(limitNote, top = 8))

        // Quota de vidéos
        content.addView(section(tr("Quota de vidéos", "Video limit")))
        videoField = ui.numberField(tr("aucun", "none"), 16f)
        content.addView(ui.centered(inlineField(tr("Au plus", "At most"), videoField, tr("vidéos par jour", "videos per day")), top = 12))
        content.addView(note(tr("Compte les vidéos courtes vues, toutes apps confondues. Vide = pas de quota.",
            "Counts short videos watched across all apps. Empty = no limit.")))

        // Apps + quota propre
        content.addView(section(tr("Apps et minuteur par app", "Apps and per-app timer")))
        content.addView(note(tr("Min/J pour cette app, en plus de la limite commune.\nVide = pas de minuteur · 0 = app bloquée.",
            "Min/day for this app, on top of the shared limit.\nEmpty = no timer · 0 = app blocked.")))
        MainActivity.APPS.forEach { (rule, name) ->
            val r = ui.row()
            val chip = ui.chip(name) { schedule.setAppEnabled(rule, !schedule.isAppEnabled(rule)); refreshChips() }
            r.addView(chip, LinearLayout.LayoutParams(ui.dp(120), -2))
            val field = ui.numberField("Min", 16f).apply { contentDescription = tr("Minuteur pour $name", "Timer for $name") }
            r.addView(field, ui.lp(ui.dp(96), -2, left = 12))
            content.addView(ui.centered(r, top = 10))
            appChips += rule to chip
            quotaFields += rule to field
        }

        // Jours
        content.addView(section(tr("Jours actifs", "Active days")))
        val daysRow = ui.row()
        I18n.dayLetters.forEachIndexed { i, letter ->
            val chip = ui.chip(letter, round = true) { schedule.toggleDay(i + 1); refreshChips() }
            chip.contentDescription = I18n.dayNames[i]
            daysRow.addView(chip, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { if (i > 0) leftMargin = ui.dp(4) })
            dayChips += (i + 1) to chip
        }
        content.addView(ui.centered(daysRow, top = 12))

        // Plages horaires
        content.addView(section(tr("Plages horaires", "Allowed hours")))
        windowsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        content.addView(ui.centered(windowsBox, top = 4))
        content.addView(ui.centered(ui.link(tr("+ Ajouter une plage", "+ Add a time range")) { addWindow() }))

        // Pause forcée
        content.addView(section(tr("Limite par session (pause forcée)", "Session limit (forced break)"), top = 28))
        content.addView(ui.centered(toggle({ schedule.pauseEnabled }, { schedule.pauseEnabled = it }), top = 12))
        pauseAfterField = ui.numberField("15", 16f)
        pauseLenField = ui.numberField("5", 16f)
        val pauseRow = ui.row()
        pauseRow.addView(ui.text(tr("Après", "After"), 13f, c.muted, ui.regular))
        pauseRow.addView(pauseAfterField, ui.lp(ui.dp(64), -2, left = 8))
        pauseRow.addView(ui.text(tr("min, pause de", "min, break of"), 13f, c.muted, ui.regular), ui.lp(-2, -2, left = 8))
        pauseRow.addView(pauseLenField, ui.lp(ui.dp(64), -2, left = 8))
        content.addView(ui.centered(pauseRow, top = 12))

        // Délai avant ouverture
        content.addView(section(tr("Délai avant ouverture", "Delay before opening"), top = 28))
        content.addView(ui.centered(toggle({ schedule.delayEnabled }, { schedule.delayEnabled = it }), top = 12))
        delayField = ui.numberField("10", 16f)
        content.addView(ui.centered(inlineField(tr("Écran « Respire » pendant", "“Breathe” screen for"), delayField, "s"), top = 12))

        // Friction progressive
        content.addView(section(tr("Friction progressive", "Gradual friction"), top = 28))
        content.addView(ui.centered(toggle({ schedule.frictionEnabled }, { schedule.frictionEnabled = it }), top = 12))
        frictionField = ui.numberField("10", 16f)
        content.addView(ui.centered(inlineField(tr("Après", "After"), frictionField, tr("min, chaque vidéo se fait attendre", "min, each video makes you wait")), top = 12))
        content.addView(note(tr("2 s, puis un peu plus à chaque vidéo (10 s au plus).", "2 s, then a bit longer with each video (10 s max).")))

        // Intention du matin
        content.addView(section(tr("Intention du jour", "Daily intention"), top = 28))
        content.addView(ui.centered(toggle({ schedule.intentionEnabled }, { schedule.intentionEnabled = it }), top = 12))
        content.addView(note(tr("À la première ouverture du jour : « Combien de temps tu veux y passer ? ». Ta réponse devient ta limite du jour si elle est plus basse.",
            "On the first opening of the day: “How much time do you want to spend here?”. Your answer becomes today's limit if it's lower.")))

        // Ressenti
        content.addView(section(tr("Ressenti après scroll", "Mood after scrolling"), top = 28))
        content.addView(ui.centered(toggle({ schedule.moodEnabled }, { schedule.moodEnabled = it }), top = 12))
        content.addView(note(tr("Après plus de 3 min de vidéos : « Comment tu te sens ? ». Le bilan est dans les statistiques.",
            "After more than 3 min of videos: “How do you feel?”. The summary is in your stats.")))

        // Banque de temps
        content.addView(section(tr("Banque de temps", "Time bank"), top = 28))
        content.addView(ui.centered(toggle({ schedule.bankEnabled }, { schedule.bankEnabled = it }), top = 12))
        bankField = ui.numberField("50", 16f)
        content.addView(ui.centered(inlineField(tr("Reporter", "Carry over"), bankField, tr("% du temps non utilisé en semaine", "% of unused weekday time")), top = 12))
        content.addView(note(tr("Ajouté à ta limite du samedi et du dimanche (2 h au plus).", "Added to your Saturday and Sunday limit (2 h max).")))

        // Alternatives
        content.addView(section(tr("Alternatives proposées au blocage", "Alternatives shown when blocked"), top = 28))
        goodAppsText = ui.text("", 14f, c.fg, ui.medium)
        content.addView(ui.centered(goodAppsText, top = 10))
        content.addView(ui.centered(ui.link(tr("Choisir jusqu'à 3 apps", "Pick up to 3 apps")) { pickGoodApps() }))

        // Notifications en attente
        content.addView(section(tr("Notifications en attente", "Hold notifications"), top = 28))
        content.addView(ui.centered(toggle({ schedule.notifGateEnabled }, { on ->
            schedule.notifGateEnabled = on
            if (on && !NotifGate.isGranted(this)) {
                Toast.makeText(this, tr("Autorise ReelsGuard dans la liste", "Allow ReelsGuard in the list"), Toast.LENGTH_LONG).show()
                runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }
        }), top = 12))
        notifNote = ui.text("", 12f, c.muted, ui.regular).apply { setLineSpacing(0f, 1.2f) }
        content.addView(ui.centered(notifNote, top = 6))

        // Temps d'avant
        content.addView(section(tr("Ton temps d'avant", "Your time before"), top = 28))
        baselineField = ui.numberField("120", 16f)
        content.addView(ui.centered(inlineField(tr("Avant ReelsGuard :", "Before ReelsGuard:"), baselineField, tr("min par jour", "min per day")), top = 12))
        content.addView(note(tr("Sert à calculer le temps récupéré.", "Used to work out the time you won back.")))

        // Sauvegarde
        content.addView(section(tr("Sauvegarde", "Backup"), top = 28))
        val backupRow = ui.row()
        backupRow.addView(ui.link(tr("Exporter", "Export")) { exportSettings() })
        backupRow.addView(ui.link(tr("Importer", "Import")) { importSettings() })
        content.addView(ui.centered(backupRow, top = 4))

        // Mode strict (édition perso) ; dans l'édition Famille, le code parent le remplace
        if (Edition.isFamily) return
        content.addView(section(tr("Mode strict", "Strict mode"), top = 28))
        content.addView(ui.centered(toggle({ schedule.strictEnabled }, {
            schedule.strictEnabled = it
            wasLocked = null
            refreshLock()
        }), top = 12))
        content.addView(note(tr("Verrouille ces réglages et la désactivation de ReelsGuard.\nPour modifier, il faut attendre 2 min.",
            "Locks these settings and turning ReelsGuard off.\nTo change them, you have to wait 2 min."), top = 10))
        content.addView(section(tr("Ami garant", "Guarantor friend"), top = 20))
        content.addView(ui.centered(toggle({ schedule.friendMode && ParentLock.hasPin(this) }, { on ->
            if (on) PinDialog.createFirst(this) { schedule.friendMode = true; schedule.strictEnabled = true; wasLocked = null; refreshChips() }
            else { schedule.friendMode = false; ParentLock.clearAll(this) }
        }), top = 12))
        content.addView(note(tr("Au lieu d'attendre 2 min, il faut le code d'un ami pour déverrouiller.",
            "Instead of waiting 2 min, you need a friend's code to unlock.")))
    }

    private fun labeled(label: String, field: EditText) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        field.contentDescription = label
        addView(field, LinearLayout.LayoutParams(ui.dp(120), -2))
        addView(ui.text(label, 12f, c.muted, ui.regular), ui.lp(-2, -2, top = 6))
    }

    // ---------- valeurs ----------

    private fun loadFields() {
        weekdayField.setText((store.pending(false) ?: store.weekdayLimit).toString())
        val we = store.pending(true) ?: store.weekendLimit
        weekendField.setText(if (we >= 0) we.toString() else "")
        videoField.setText(schedule.videoLimit.let { if (it >= 0) "$it" else "" })
        quotaFields.forEach { (rule, f) -> store.appQuota(rule).let { f.setText(if (it >= 0) "$it" else "") } }
        pauseAfterField.setText("${schedule.pauseAfterMin}")
        pauseLenField.setText("${schedule.pauseLengthMin}")
        delayField.setText("${schedule.delaySeconds}")
        frictionField.setText("${schedule.frictionAfterMin}")
        bankField.setText("${schedule.bankPercent}")
        baselineField.setText("${schedule.baselineMin}")
        snapshot = fields.map { it.text.toString().trim() }
        refreshLimitNote()
        if (::saveButton.isInitialized) updateSaveButton()
    }

    /** Enregistre tous les nombres. Retourne false si une valeur est invalide. */
    private fun save(): Boolean {
        if (schedule.isLocked()) return false
        val wd = weekdayField.text.toString().trim().toIntOrNull()
        if (wd == null) {
            Toast.makeText(this, tr("Entre une limite pour la semaine", "Enter a weekday limit"), Toast.LENGTH_SHORT).show()
            return false
        }
        val weNow = store.setLimit(weekendField.text.toString().toIntOrNull() ?: -1, weekend = true)
        val wdNow = store.setLimit(wd, weekend = false)
        schedule.videoLimit = videoField.text.toString().trim().toIntOrNull() ?: -1
        quotaFields.forEach { (rule, f) -> store.setAppQuota(rule, f.text.toString().trim().toIntOrNull() ?: -1) }
        pauseAfterField.text.toString().toIntOrNull()?.let { schedule.pauseAfterMin = it }
        pauseLenField.text.toString().toIntOrNull()?.let { schedule.pauseLengthMin = it }
        delayField.text.toString().toIntOrNull()?.let { schedule.delaySeconds = it }
        frictionField.text.toString().toIntOrNull()?.let { schedule.frictionAfterMin = it }
        bankField.text.toString().toIntOrNull()?.let { schedule.bankPercent = it }
        baselineField.text.toString().toIntOrNull()?.let { schedule.baselineMin = it }

        Toast.makeText(this, if (wdNow && weNow) tr("Enregistré", "Saved")
            else tr("Enregistré · hausse de limite active demain", "Saved · higher limit starts tomorrow"), Toast.LENGTH_SHORT).show()
        currentFocus?.let {
            it.clearFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0)
        }
        loadFields()
        RemainingWidget.update(this)
        return true
    }

    private fun refreshLimitNote() {
        val parts = mutableListOf<String>()
        store.pending(false)?.let { parts += tr("semaine : $it min", "weekdays: $it min") }
        store.pending(true)?.let { parts += tr("week-end : ", "weekend: ") + if (it < 0) tr("comme la semaine", "same as weekdays") else "$it min" }
        limitNote.text = if (parts.isEmpty()) "" else tr("À partir de demain · ", "From tomorrow · ") + parts.joinToString(" · ")
        limitNote.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
    }

    // ---------- puces et plages ----------

    private fun refreshChips() {
        appChips.forEach { (rule, chip) -> ui.styleChip(chip, schedule.isAppEnabled(rule)) }
        val days = schedule.activeDays
        dayChips.forEach { (d, chip) -> ui.styleChip(chip, d in days) }
        toggles.forEach { (chip, get) ->
            val on = get()
            chip.text = if (on) tr("Activé", "On") else tr("Désactivé", "Off")
            ui.styleChip(chip, on)
        }
        goodAppsText.text = goodAppsLabel()
        notifNote.text = when {
            !schedule.notifGateEnabled -> tr("Pendant un blocage, les notifications des apps surveillées sont reportées.",
                "While blocked, notifications from watched apps are held back.")
            NotifGate.isGranted(this) -> tr("${NotifGate.heldCount(this)} notifications mises en attente jusqu'ici.",
                "${NotifGate.heldCount(this)} notifications held so far.")
            else -> tr("Accès aux notifications non accordé.", "Notification access not granted.")
        }
        renderWindows()
        applyLock(schedule.isLocked())
    }

    private fun goodAppsLabel(): String {
        val pm = packageManager
        val names = schedule.goodApps.mapNotNull { p ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrNull()
        }
        return if (names.isEmpty()) tr("Aucune (une idée d'activité est proposée)", "None (an activity idea is shown)") else names.joinToString(" · ")
    }

    private fun pickGoodApps() {
        if (schedule.isLocked()) return
        val apps = FamilyConfig.launchableApps(this).filter { AppRules.forPackage(it.first) == null }
        val chosen = schedule.goodApps.toMutableSet()
        val checked = apps.map { it.first in chosen }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(tr("Bonnes apps (3 max)", "Good apps (3 max)"))
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { d, which, isChecked ->
                if (isChecked && chosen.size >= 3) {
                    (d as AlertDialog).listView.setItemChecked(which, false)
                    Toast.makeText(this, tr("3 apps au maximum", "3 apps maximum"), Toast.LENGTH_SHORT).show()
                } else if (isChecked) chosen += apps[which].first else chosen -= apps[which].first
            }
            .setPositiveButton("OK") { _, _ -> schedule.goodApps = chosen.toList(); refreshChips() }
            .setNegativeButton(tr("Annuler", "Cancel"), null)
            .show()
    }

    private fun renderWindows() {
        windowsBox.removeAllViews()
        val list = schedule.windows
        if (list.isEmpty()) {
            windowsBox.addView(ui.centered(ui.text(tr("Toute la journée", "All day"), 14f, c.fg, ui.medium), top = 12))
            return
        }
        list.forEachIndexed { i, w ->
            val r = ui.row()
            val start = ui.chip(Schedule.fmt(w.start)) { pickTime(w.start) { schedule.replaceWindow(i, w.copy(start = it)) } }
            val end = ui.chip(Schedule.fmt(w.end)) { pickTime(w.end) { schedule.replaceWindow(i, w.copy(end = it)) } }
            ui.styleChip(start, true); ui.styleChip(end, true)
            r.addView(start)
            r.addView(ui.text("→", 15f, c.muted, ui.regular), ui.lp(-2, -2, left = 10))
            r.addView(end, ui.lp(-2, -2, left = 10))
            r.addView(ui.text("✕", 15f, c.muted, ui.regular).apply {
                contentDescription = tr("Supprimer la plage", "Remove time range")
                setPadding(ui.dp(14), ui.dp(12), ui.dp(6), ui.dp(12))
                setOnClickListener { schedule.removeWindow(i); refreshChips() }
            })
            windowsBox.addView(ui.centered(r, top = 10))
        }
    }

    private fun addWindow() {
        if (schedule.isLocked()) return
        val last = schedule.windows.lastOrNull()
        val w = if (last == null) Schedule.Window(8 * 60, 16 * 60)
        else Schedule.Window((last.end + 60) % 1440, (last.end + 180) % 1440)
        schedule.addWindow(w)
        refreshChips()
    }

    private fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
        if (schedule.isLocked()) return
        TimePickerDialog(this, { _, h, m ->
            onPicked(h * 60 + m)
            refreshChips()
        }, initial / 60, initial % 60, true).show()
    }

    // ---------- sauvegarde ----------

    private fun exportSettings() {
        AlertDialog.Builder(this)
            .setTitle(tr("Exporter les réglages", "Export settings"))
            .setMessage(tr("Inclure aussi l'historique des 30 derniers jours ? Les codes ne sont jamais exportés.",
                "Also include the last 30 days of history? Codes are never exported."))
            .setPositiveButton(tr("Avec l'historique", "With history")) { _, _ -> startExport(true) }
            .setNegativeButton(tr("Réglages seuls", "Settings only")) { _, _ -> startExport(false) }
            .show()
    }

    private var exportWithHistory = false

    private fun startExport(withHistory: Boolean) {
        exportWithHistory = withHistory
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "reelsguard-${store.today()}.json")
        runCatching { startActivityForResult(i, REQ_EXPORT) }
    }

    private fun importSettings() {
        if (schedule.isLocked()) return
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        runCatching { startActivityForResult(i, REQ_IMPORT) }
    }

    @Deprecated("API simple, compatible toutes versions")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_EXPORT -> runCatching {
                store.flush()
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.export(this, exportWithHistory).toByteArray()) }
                Toast.makeText(this, tr("Réglages exportés", "Settings exported"), Toast.LENGTH_SHORT).show()
            }.onFailure { Toast.makeText(this, tr("Export impossible", "Export failed"), Toast.LENGTH_SHORT).show() }
            REQ_IMPORT -> {
                if (schedule.isLocked()) return
                val json = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes().take(500_000).toByteArray().toString(Charsets.UTF_8) } }.getOrNull()
                val n = json?.let { Backup.import(this, it) } ?: -1
                Toast.makeText(this, if (n < 0) tr("Fichier non reconnu", "Unrecognised file")
                    else tr("$n réglages importés", "$n settings imported"), Toast.LENGTH_SHORT).show()
                if (n >= 0) { store = UsageStore(this); loadFields(); refreshChips() }
            }
        }
    }

    // ---------- mode strict ----------

    private fun refreshLock() {
        val locked = schedule.isLocked()
        if (locked != wasLocked) {
            wasLocked = locked
            applyLock(locked)
        }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        if (Edition.isFamily) {
            lockText.visibility = View.VISIBLE
            lockButton.visibility = if (locked) View.VISIBLE else View.GONE
            lockButton.text = tr("Code parent", "Parent code")
            lockText.text = if (locked) tr("Réglages protégés par le code parent", "Settings protected by the parent code")
            else tr("Session parent jusqu'à ", "Parent session until ") + time.format(Date(ParentLock.sessionUntil(this)))
            return
        }
        val friend = schedule.friendMode && ParentLock.hasPin(this)
        when {
            !schedule.strictEnabled -> {
                lockText.visibility = View.GONE
                lockButton.visibility = View.GONE
            }
            locked && !friend && schedule.isUnlockPending() -> {
                val s = schedule.unlockWaitMs() / 1000
                lockText.text = tr("Déverrouillage dans ", "Unlocking in ") + "%d:%02d".format(s / 60, s % 60)
                lockText.visibility = View.VISIBLE
                lockButton.visibility = View.GONE
            }
            locked -> {
                lockText.text = if (friend) tr("Mode strict : il faut le code de ton ami garant", "Strict mode: your guarantor's code is needed")
                else tr("Mode strict : réglages verrouillés", "Strict mode: settings locked")
                lockButton.text = if (friend) tr("Code de l'ami garant", "Guarantor code") else tr("Déverrouiller (2 min)", "Unlock (2 min)")
                lockText.visibility = View.VISIBLE
                lockButton.visibility = View.VISIBLE
            }
            else -> {
                lockText.text = tr("Déverrouillé jusqu'à ", "Unlocked until ") + time.format(Date(schedule.unlockedUntil()))
                lockText.visibility = View.VISIBLE
                lockButton.visibility = View.GONE
            }
        }
    }

    private fun applyLock(locked: Boolean) {
        ui.setEnabledDeep(content, !locked)
        content.alpha = if (locked) 0.35f else 1f
        if (::saveButton.isInitialized) updateSaveButton()
    }

    companion object {
        private const val REQ_EXPORT = 41
        private const val REQ_IMPORT = 42
    }
}
