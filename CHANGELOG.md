# Changelog

Toutes les évolutions notables de ReelsGuard sont listées ici.
Le projet suit le [versionnage sémantique](https://semver.org/lang/fr/) : une hausse du numéro **majeur** rend la mise à jour obligatoire dans l'application.

## [1.2.0] - 2026-12-15

### Ajouté
- **Quota de vidéos** : nombre maximal de vidéos courtes par jour, toutes apps confondues. Le compteur du jour s'affiche à l'accueil.
- **Friction progressive** : après 10 min de visionnage continu, chaque nouvelle vidéo se fait attendre (2 s, puis un peu plus à chaque vidéo, 10 s au plus).
- **Intention du jour** : à la première ouverture, « Combien de temps tu veux y passer ? ». La réponse devient la limite du jour si elle est plus basse.
- **Alternatives au blocage** : l'écran de blocage propose jusqu'à 3 « bonnes apps » choisies, ou une idée d'activité.
- **Temps récupéré** : par rapport à ton temps d'avant (demandé à l'accueil), avec ses équivalences (films, livres, km de marche).
- **Mode Focus** : un bouton à l'accueil et une tuile dans les réglages rapides bloquent les vidéos courtes pendant 25 ou 50 min.
- **Notifications en attente** (facultatif) : pendant un blocage, les notifications des apps surveillées sont reportées.
- **Badges, niveaux et défis de la semaine**, avec une notification à chaque nouveau badge.
- **Banque de temps** : une part du temps non utilisé en semaine s'ajoute au week-end (2 h au plus).
- **Ressenti après scroll** (facultatif) : après plus de 3 min de vidéos, « Comment tu te sens ? », avec un bilan dans les statistiques.
- **Ami garant** : en mode strict, le code d'un ami peut remplacer l'attente de 2 min.
- **Statistiques** : 7 ou 30 jours, comparaison avec la semaine précédente, badges, défis, ressenti.
- **Accueil en 3 écrans** au premier lancement : temps d'avant, objectif, apps.
- **Export / import des réglages** (fichier JSON, sans les codes).
- **Signaler un problème** : ouvre un ticket GitHub prérempli avec un rapport anonyme, à relire avant envoi.
- **Application en anglais** quand le téléphone n'est pas en français.
- Règles de détection à distance : quand une app change son interface, de nouveaux identifiants peuvent être ajoutés sans nouvelle version (fichier public `rules/rules.json`, vérifié une fois par jour).
- Étape « démarrage automatique » dans le mode d'emploi pour Xiaomi, Oppo/Realme/OnePlus, Huawei/Honor et Vivo.

### Modifié
- **Anti-triche** : changer la date ou l'heure du téléphone ne remet plus les compteurs à zéro et ne raccourcit plus les attentes.
- **Batterie** : le service réagit aux changements d'app au lieu de tout vérifier chaque seconde ; il ralentit hors des apps surveillées et quasiment s'arrête écran éteint. Les compteurs sont écrits toutes les 30 s au lieu de chaque seconde, et les parcours de l'écran sont limités.
- Mode strict : plus de pages de réglages constructeurs protégées (Xiaomi, Oppo, OnePlus, Honor, Vivo, Transsion, installeurs).
- Diagnostic anonymisé par défaut : identifiants et positions seulement, sans les textes affichés.
- Tablettes : contenu centré et limité en largeur ; meilleure prise en charge de TalkBack et des grandes polices.
- Android 15 (API 35), Gradle 8.11, Kotlin 2.0 ; tests automatiques ajoutés.
- Build F-Droid possible (`-Pfdroid`) : sans vérification de mise à jour, compilation reproductible.

## [1.1.1] - 2026-10-29

### Modifié
- Minuteur par app : **0 bloque l'app** (bouton masqué et sortie immédiate des vidéos courtes). Laisser la case vide = pas de minuteur propre, seule la limite commune s'applique.
- Par défaut, seuls Instagram, YouTube et TikTok sont surveillés. Facebook, Snapchat, X, Reddit, Pinterest, Twitch et Threads restent disponibles et s'activent dans Réglages → Apps.

## [1.1.0] - 2026-10-29

### Ajouté
- Versions web : Instagram, YouTube, TikTok, Facebook, Snapchat, X, Pinterest, Twitch et Threads sont aussi limités dans le navigateur (Chrome, Samsung Internet, Firefox, Edge, Brave, Opera, DuckDuckGo, Vivaldi, Kiwi). Le temps passé compte dans la même limite que les apps.

### Corrigé
- Notifications : après un refus, Android ne redemande plus. Un bouton « Activer les notifications » s'affiche tant qu'elles sont coupées et ouvre directement le bon réglage.
- YouTube : l'écran « Respire » pouvait apparaître toutes les minutes pendant une vidéo normale. La détection des Shorts ignore désormais les éléments hors écran et demande 2 secondes de visionnage avant de réagir ; « Respire » ne revient pas avant 5 minutes.

## [1.0.1] - 2026-10-28

### Corrigé
- Réglages : les minutes par app (et les autres nombres) n'étaient enregistrées qu'avec le bouton tout en bas de la page, facile à manquer. Le bouton « Enregistrer les modifications » est désormais fixé en bas de l'écran, apparaît dès qu'un nombre change, et l'app demande quoi faire si tu quittes sans enregistrer.

### Amélioré
- Limite par jour plus claire : « Min/J la semaine » et « Min/J le week-end ».
- Activation : écran dédié, impossible à ignorer tant que le service n'est pas actif, avec des étapes détaillées dans l'ordre (message de refus, paramètres restreints, activation, batterie, notifications) et un bouton qui ouvre directement le bon écran.

## [1.0.0] - 2026-10-27

Première version publique.

### Limiter
- Limite quotidienne commune à toutes les apps choisies, avec limite différente le week-end en option.
- Quota propre à chaque app, inclus dans la limite commune.
- Jours actifs et plages horaires multiples (une plage peut passer minuit).
- Anti-craquage : baisser une limite s'applique tout de suite, l'augmenter seulement le lendemain.

### Bloquer
- Bouton Reels / Shorts / Spotlight masqué par un cache de la couleur exacte de la barre (Android 11+).
- Sortie automatique des vidéos courtes (retour, ou profil sur TikTok ; écran d'accueil pour Pinterest, Twitch et Threads).
- Pause forcée après un temps de visionnage continu (15 min → 5 min par défaut, réglable).
- Écran « Respire » avant chaque ouverture (10 s par défaut, réglable).
- Mode strict : réglages verrouillés, déverrouillage après 2 min d'attente, pages Paramètres de ReelsGuard inaccessibles.

### Apps prises en charge
- Instagram (Reels), YouTube (Shorts), TikTok (fil), Facebook (Reels), Snapchat (Spotlight), X et Reddit (lecteur vidéo plein écran), Pinterest, Twitch et Threads (app entière).

### Suivre
- Temps restant en direct, détail par app, historique des 7 derniers jours, moyenne et série de jours sous la limite.
- Widget d'écran d'accueil et notification discrète du temps restant.

### Application
- Mises à jour : notification pour une version mineure, écran obligatoire pour une version majeure.
- Mode d'emploi intégré, diagnostic partageable, mentions légales et politique de confidentialité intégrées.

[1.1.1]: https://github.com/natrasta2dev/reelsguard/releases/tag/v1.1.1
[1.1.0]: https://github.com/natrasta2dev/reelsguard/releases/tag/v1.1.0
[1.0.1]: https://github.com/natrasta2dev/reelsguard/releases/tag/v1.0.1
[1.0.0]: https://github.com/natrasta2dev/reelsguard/releases/tag/v1.0.0
