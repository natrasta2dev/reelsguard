# Politique de confidentialité — ReelsGuard

*Dernière mise à jour : 29 octobre 2026*

ReelsGuard est édité par **Cod'Apps** ([codapps.fr](https://codapps.fr)). Cette politique décrit ce que l'application fait des informations présentes sur ton téléphone.

## En résumé

ReelsGuard **ne collecte, ne vend et ne transmet aucune donnée personnelle** à l'éditeur ni à des tiers. Il n'y a ni compte, ni publicité, ni outil de mesure d'audience, ni serveur appartenant à l'éditeur.

## Service d'accessibilité

ReelsGuard utilise l'API d'accessibilité d'Android (`AccessibilityService`) uniquement pour :

- savoir quelle application est au premier plan ;
- dans un navigateur, lire l'adresse de la page affichée pour reconnaître les sites concernés (Instagram, YouTube, TikTok…). Cette adresse est comparée sur l'appareil, puis oubliée : elle n'est **ni enregistrée, ni transmise**, et l'historique de navigation n'est pas consulté ;
- détecter si des vidéos courtes sont affichées dans les applications que tu as choisies ;
- masquer le bouton correspondant et revenir en arrière une fois ta limite atteinte ;
- en mode strict, fermer les pages des Paramètres qui concernent ReelsGuard.

Aucune saisie (mots de passe, messages, formulaires) n'est lue ni enregistrée. Le contenu des écrans n'est ni stocké, ni transmis.

## Données stockées sur l'appareil

Uniquement dans le stockage privé de l'application :

- tes réglages (limites, apps, jours, plages, options) ;
- le temps passé et le nombre de vidéos par jour et par application, tes intentions et ressentis notés, sur les 30 derniers jours ;
- tes statistiques cumulées (jours sous la limite, temps récupéré) et tes badges.

## Captures d'écran

Sur Android 11 et plus, pour donner au cache la couleur exacte de la barre de navigation, ReelsGuard lit quelques pixels d'une capture d'écran **en mémoire**, puis la détruit immédiatement. Aucune image n'est enregistrée ni envoyée.

## Diagnostic

Le diagnostic est **désactivé par défaut**. Une fois activé, il enregistre sur l'appareil la structure de l'écran de l'application surveillée : identifiants techniques et positions des éléments, **sans les textes affichés**. Il n'est partagé que si tu le décides.

« Signaler un problème » ouvre une page GitHub préremplie avec un rapport anonyme (version de ReelsGuard et d'Android, modèle de téléphone, réglages activés, dernières erreurs internes). Rien n'est envoyé tant que tu ne valides pas toi-même le ticket sur GitHub.

## Connexions réseau

Au plus toutes les 6 heures (et quand tu le demandes), ReelsGuard interroge l'API publique de GitHub pour savoir si une nouvelle version existe. GitHub reçoit alors ton adresse IP et la version de ReelsGuard, comme pour toute visite d'une page web. Voir la [déclaration de confidentialité de GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement). La version F-Droid ne fait pas cette vérification.

Au plus une fois par jour, ReelsGuard télécharge le fichier public [`rules/rules.json`](rules/rules.json) depuis `raw.githubusercontent.com`. Il contient des identifiants d'interface supplémentaires pour suivre les changements des applications surveillées. C'est un simple téléchargement : rien n'est envoyé à part ton adresse IP, et ces règles ne peuvent qu'ajouter des éléments à détecter, jamais désactiver une protection.

Les liens (site Cod'Apps, GitHub, téléchargement d'une mise à jour) s'ouvrent dans ton navigateur.

## Notifications

Les notifications (temps restant, badges, mises à jour) sont générées localement, sans serveur.

**Notifications en attente** (désactivé par défaut) : si tu l'actives et accordes à ReelsGuard l'accès aux notifications, il regarde seulement **quelle application** envoie une notification, pour la reporter pendant un blocage. Le contenu des notifications n'est ni lu, ni enregistré, ni transmis.

## Heure du téléphone

Pour qu'il ne suffise pas de changer l'heure pour remettre les compteurs à zéro, ReelsGuard mémorise sur l'appareil l'écart entre l'heure affichée et l'horloge interne du téléphone. Aucune donnée n'est transmise.

## Export des réglages

L'export crée un fichier JSON à l'endroit que tu choisis. Il contient tes réglages et, si tu le demandes, l'historique des 30 derniers jours ; jamais les codes (parent, ami garant, secours).

## Édition Famille (contrôle parental)

ReelsGuard Famille est installé et configuré par un parent sur le téléphone d'un enfant. En plus de ce qui précède :

- **Code parent et code de secours** : stockés sur l'appareil uniquement sous forme d'empreinte chiffrée (PBKDF2), jamais en clair.
- **Données de l'enfant** : temps passé par app et par jour, apps limitées ou autorisées, plages de couvre-feu et de temps scolaire, et compteurs du rapport (pages protégées refermées, navigation privée bloquée, demandes de temps, codes erronés). Elles restent sur l'appareil 30 jours au plus et ne sont **jamais transmises** : il n'y a ni compte, ni serveur.
- **Liste des apps installées** : lue sur l'appareil pour que le parent choisisse celles à limiter ou à autoriser, jamais envoyée.
- **Navigation privée** : l'interface du navigateur (pas le contenu des pages) est examinée pour reconnaître ce mode et le fermer.
- **Transparence** : l'application reste visible et affiche une notification permanente « Contrôle parental actif ». Elle ne lit ni messages, ni photos, ni mots de passe.
- Le parent confirme, à l'installation, être le parent ou le responsable légal de l'enfant et l'avoir informé.

## Tes droits

Tu peux supprimer toutes les données à tout moment : Paramètres Android → Applications → ReelsGuard → Stockage → *Effacer les données*, ou en désinstallant l'application.

Comme aucune donnée n'est transmise à l'éditeur, celui-ci n'en détient aucune te concernant. Pour toute question, contacte Cod'Apps via [codapps.fr](https://codapps.fr). Tu peux aussi adresser une réclamation à la [CNIL](https://www.cnil.fr).

## Modifications

Toute modification de cette politique est publiée dans ce fichier et dans l'application, et signalée dans le [CHANGELOG](CHANGELOG.md).
