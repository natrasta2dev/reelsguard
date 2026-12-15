package fr.codapps.reelsguard

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Fenêtres de saisie des codes : code parent (édition Famille) ou code de l'ami garant
 * (édition perso, mode strict). Vérifier, créer, changer, ajouter un parent, récupérer.
 */
object PinDialog {

    /** « code parent » ou « code de l'ami garant ». */
    fun codeName() = if (Edition.isFamily) tr("code parent", "parent code") else tr("code de l'ami garant", "guarantor code")
    private fun codeTitle() = codeName().replaceFirstChar { it.uppercase() }

    private fun field(a: Activity, hint: String, numeric: Boolean = true) = EditText(a).apply {
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        this.hint = hint
        gravity = Gravity.CENTER
        textSize = 24f
    }

    private fun box(a: Activity, vararg views: android.view.View) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        val p = (20 * a.resources.displayMetrics.density).toInt()
        setPadding(p, p / 2, p, 0)
        views.forEach { addView(it) }
    }

    private fun info(a: Activity, s: String) = TextView(a).apply { text = s; textSize = 13f }

    private fun toast(a: Activity, s: String) = Toast.makeText(a, s, Toast.LENGTH_LONG).show()

    private fun lockedMsg(a: Activity): String {
        val s = (ParentLock.lockedForMs(a) / 1000).toInt()
        val t = "${s / 60}:${String.format(java.util.Locale.ROOT, "%02d", s % 60)}"
        return tr("Trop d'essais. Réessaie dans $t.", "Too many attempts. Try again in $t.")
    }

    /** Demande le code ; [onOk] est appelé si la session est (ou était déjà) ouverte. */
    fun require(a: Activity, reason: String = codeTitle(), onCancel: (() -> Unit)? = null, onOk: () -> Unit) {
        if (ParentLock.sessionActive(a)) { onOk(); return }
        if (ParentLock.lockedForMs(a) > 0) { toast(a, lockedMsg(a)); onCancel?.invoke(); return }
        val f = field(a, codeTitle())
        AlertDialog.Builder(a)
            .setTitle(reason)
            .setView(box(a, f))
            .setPositiveButton(tr("Valider", "OK")) { _, _ ->
                when (ParentLock.checkPin(a, f.text.toString())) {
                    ParentLock.Result.OK -> onOk()
                    ParentLock.Result.LOCKED -> { toast(a, lockedMsg(a)); onCancel?.invoke() }
                    ParentLock.Result.WRONG -> {
                        toast(a, if (ParentLock.lockedForMs(a) > 0) lockedMsg(a) else tr("Code incorrect", "Wrong code"))
                        onCancel?.invoke()
                    }
                }
            }
            .setNeutralButton(tr("Code oublié ?", "Forgot code?")) { _, _ -> recover(a, onOk) }
            .setNegativeButton(tr("Annuler", "Cancel")) { _, _ -> onCancel?.invoke() }
            .setOnCancelListener { onCancel?.invoke() }
            .show()
    }

    private fun askPinTwice(a: Activity, title: String, intro: String, withName: Boolean, onValid: (name: String, pin: String) -> Unit) {
        val name = EditText(a).apply {
            hint = tr("Prénom (ex. Maman, Papa)", "Name (e.g. Mum, Dad)")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val f1 = field(a, tr("4 à 8 chiffres", "4 to 8 digits"))
        val f2 = field(a, tr("Confirme le code", "Confirm the code"))
        val views = if (withName) arrayOf(info(a, intro), name, f1, f2) else arrayOf(info(a, intro), f1, f2)
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(box(a, *views))
            .setCancelable(false)
            .setPositiveButton(tr("Enregistrer", "Save")) { _, _ ->
                val p1 = f1.text.toString(); val p2 = f2.text.toString()
                when {
                    !ParentLock.isValidPin(p1) -> {
                        toast(a, tr("Le code doit faire 4 à 8 chiffres", "The code must be 4 to 8 digits"))
                        askPinTwice(a, title, intro, withName, onValid)
                    }
                    p1 != p2 -> {
                        toast(a, tr("Les deux codes ne sont pas identiques", "The two codes don't match"))
                        askPinTwice(a, title, intro, withName, onValid)
                    }
                    else -> onValid(name.text.toString(), p1)
                }
            }
            .setNegativeButton(tr("Annuler", "Cancel"), null)
            .show()
    }

    /** Premier code : parent n°1 (Famille) ou ami garant (perso), puis affichage du code de secours. */
    fun createFirst(a: Activity, onDone: () -> Unit) {
        val family = Edition.isFamily
        val title = if (family) tr("Crée le code parent", "Create the parent code") else tr("Code de ton ami garant", "Your guarantor's code")
        val intro = if (family)
            tr("Ce code protège les réglages, la désactivation et la désinstallation. Ne le donne pas à l'enfant.",
                "This code protects settings, turning off and uninstalling. Don't give it to the child.")
        else tr("Donne ton téléphone à ton ami : il choisit un code que tu ne connais pas. Il sera demandé pour modifier tes réglages.",
            "Hand your phone to your friend: they pick a code you don't know. It will be needed to change your settings.")
        askPinTwice(a, title, intro, withName = family) { name, pin ->
            val label = if (family) name.ifBlank { tr("Parent 1", "Parent 1") } else tr("Ami garant", "Guarantor")
            showRecovery(a, ParentLock.createFirst(a, label, pin), onDone)
        }
    }

    /** Change le code du parent connecté (ou de l'ami garant). */
    fun change(a: Activity, onDone: () -> Unit) {
        require(a) {
            askPinTwice(a, tr("Nouveau code", "New code"), tr("Choisis un nouveau code.", "Choose a new code."), withName = false) { _, pin ->
                ParentLock.setPin(a, ParentLock.sessionParent(a), pin)
                toast(a, tr("Code changé", "Code changed")); onDone()
            }
        }
    }

    /** Édition Famille : ajoute un parent avec son propre code. */
    fun addParent(a: Activity, onDone: () -> Unit) {
        require(a) {
            if (ParentLock.count(a) >= ParentLock.MAX_PARENTS) {
                toast(a, tr("4 parents au maximum", "4 parents maximum"))
            } else {
                askPinTwice(a, tr("Ajouter un parent", "Add a parent"),
                    tr("Le nouveau parent choisit son propre code.", "The new parent picks their own code."), withName = true) { name, pin ->
                    ParentLock.addParent(a, name, pin)
                    toast(a, tr("Parent ajouté", "Parent added")); onDone()
                }
            }
        }
    }

    private fun showRecovery(a: Activity, code: String, onDone: () -> Unit) {
        val t = TextView(a).apply {
            text = code
            textSize = 30f
            gravity = Gravity.CENTER
            setTextIsSelectable(true)
            letterSpacing = 0.08f
        }
        AlertDialog.Builder(a)
            .setTitle(tr("Code de secours", "Recovery code"))
            .setView(box(a, info(a, tr(
                "Note ce code de secours et garde-le en lieu sûr. Il permet de choisir un nouveau code en cas d'oubli. Il ne sera plus jamais affiché.",
                "Write down this recovery code and keep it safe. It lets you choose a new code if you forget yours. It will never be shown again.")), t))
            .setCancelable(false)
            .setPositiveButton(tr("Je l'ai noté", "I wrote it down")) { _, _ -> onDone() }
            .show()
    }

    private fun recover(a: Activity, onOk: () -> Unit) {
        val f = field(a, "XXXX-XXXX-XXXX", numeric = false)
        AlertDialog.Builder(a)
            .setTitle(tr("Code de secours", "Recovery code"))
            .setView(box(a, f))
            .setPositiveButton(tr("Valider", "OK")) { _, _ ->
                when (ParentLock.checkRecovery(a, f.text.toString())) {
                    ParentLock.Result.OK -> askPinTwice(a, tr("Nouveau code", "New code"),
                        tr("Choisis un nouveau code.", "Choose a new code."), withName = false) { _, pin ->
                        ParentLock.setPin(a, 0, pin)
                        showRecovery(a, ParentLock.newRecovery(a)) { onOk() }
                    }
                    ParentLock.Result.LOCKED -> toast(a, lockedMsg(a))
                    ParentLock.Result.WRONG -> toast(a, tr("Code de secours incorrect", "Wrong recovery code"))
                }
            }
            .setNegativeButton(tr("Annuler", "Cancel"), null)
            .show()
    }
}
