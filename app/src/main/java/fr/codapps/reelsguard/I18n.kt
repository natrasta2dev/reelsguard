package fr.codapps.reelsguard

import java.util.Locale

/**
 * Traduction de l'interface : français si le téléphone est en français, anglais sinon.
 *
 * Chaque texte est écrit dans les deux langues à l'endroit où il est utilisé :
 * `tr("Réglages", "Settings")`. Les textes avec des valeurs restent de simples gabarits Kotlin :
 * `tr("$n min restantes", "$n min left")`. Pour ajouter une langue, il suffit d'étendre [tr].
 */
object I18n {
    /** Langue lue à chaque appel : suit un changement de langue du téléphone sans redémarrer l'app. */
    val isFrench: Boolean get() = Locale.getDefault().language == "fr"

    /** Initiales des jours, du lundi au dimanche. */
    val dayLetters: List<String> get() = if (isFrench) listOf("L", "M", "M", "J", "V", "S", "D") else listOf("M", "T", "W", "T", "F", "S", "S")

    /** Noms courts des jours, du lundi au dimanche. */
    val dayShort: List<String> get() = if (isFrench) listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim") else listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /** Noms complets des jours, pour la lecture d'écran. */
    val dayNames: List<String> get() = if (isFrench)
        listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
    else listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
}

/** Texte de l'interface dans la langue du téléphone (français ou anglais). */
fun tr(fr: String, en: String): String = if (I18n.isFrench) fr else en

/** « 1 h 05 » ou « 45 min ». */
fun fmtMinutes(min: Long): String = if (min >= 60) "${min / 60} h ${String.format(Locale.ROOT, "%02d", min % 60)}" else "$min min"
