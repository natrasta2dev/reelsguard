package fr.codapps.reelsguard

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Réglages propres à certains constructeurs (Xiaomi, Oppo/Realme/OnePlus, Huawei/Honor, Vivo, Samsung)
 * qui arrêtent les services en arrière-plan. Sans ces réglages, ReelsGuard peut cesser de compter.
 */
object OemTips {

    private val brand get() = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()

    private fun isAny(vararg names: String) = names.any { it in brand }

    /** Précision ajoutée à l'étape « Batterie non restreinte ». */
    fun batteryHint(): String = when {
        isAny("xiaomi", "redmi", "poco") -> tr("\nXiaomi : Économiseur de batterie → « Aucune restriction ».", "\nXiaomi: Battery saver → “No restrictions”.")
        isAny("huawei", "honor") -> tr("\nHuawei/Honor : Lancement d'applis → ReelsGuard → gestion manuelle, tout activer.",
            "\nHuawei/Honor: App launch → ReelsGuard → manage manually, turn everything on.")
        isAny("oppo", "realme", "oneplus") -> tr("\nOppo/Realme/OnePlus : Utilisation de la batterie → autoriser l'activité en arrière-plan.",
            "\nOppo/Realme/OnePlus: Battery usage → allow background activity.")
        isAny("samsung") -> tr("\nSamsung : vérifie que ReelsGuard n'est pas dans « Applications en veille ».",
            "\nSamsung: make sure ReelsGuard isn't in “Sleeping apps”.")
        else -> ""
    }

    /** Étape supplémentaire (titre, texte, ouverture) pour les marques qui ont un gestionnaire de démarrage. */
    fun extraStep(a: Activity): Triple<String, String, () -> Unit>? {
        val candidates: List<ComponentName> = when {
            isAny("xiaomi", "redmi", "poco") -> listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            isAny("huawei", "honor") -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"))
            isAny("oppo", "realme", "oneplus") -> listOf(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"))
            isAny("vivo", "iqoo") -> listOf(
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"))
            else -> emptyList()
        }
        val pm = a.packageManager
        val target = candidates.firstOrNull { cn ->
            runCatching { pm.resolveActivity(Intent().setComponent(cn), 0) != null }.getOrDefault(false)
        } ?: return null
        return Triple(
            tr("Autoriser le démarrage automatique", "Allow auto-start"),
            tr("Ton téléphone a un gestionnaire de démarrage : active ReelsGuard dans la liste pour qu'il ne soit jamais arrêté.",
                "Your phone has a startup manager: turn ReelsGuard on in the list so it's never stopped."),
        ) {
            runCatching { a.startActivity(Intent().setComponent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
                a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:${a.packageName}")))
            }
        }
    }
}
