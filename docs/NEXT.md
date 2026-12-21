# Roadly Next · dossier de validation

## Périmètre et références

Branche locale `codex/roadly-next`. Référence reproductible `restore/roadly-303` à c49f9e1. Aucune modification des deux dépôts Synxio. Inventaire par git ls-files, lecture automatisée des sources Kotlin, XML, Gradle Kotlin, TS, TSX, CSS, Rust, Python, PowerShell et YAML, recherche des doublons exacts, puis revue ciblée des composants critiques. Les nombres de lignes incluent les tests. Les fichiers générés, binaires et secrets locaux sont hors revue manuelle.

| Source locale | Fichiers suivis | Lignes analysées | Décision |
|---|---:|---:|---|
| Synxio Play 62b5f75 | 906 | 136 212 | Reprendre les contrôles du poste, de la référence et des artefacts de release-local.ps1. Les DLL de Tauri/Rust et la permutation de répertoires exécutables ne conviennent pas aux mises à jour Android. |
| Synxio Media Player 3181529 | 1 023 | 91 955 | Retenir le point d’entrée local, le contrôle du signataire, les mesures sur appareil et la galerie de tests. La signature distante seule de sign-only.yml reste une piste. |
| Roadly c49f9e1 | 1 000 | 86 142 | Conserver Kotlin, Hilt, Room, DataStore, Compose et MapLibre. NavigationSession (1 407 lignes), NavigationScreen (1 028) et SettingsScreen (960) concentrent la complexité. Les manifestes minimaux identiques sont requis par les modules. |

### Repères de conception

Les quatre visuels fournis guident le bleu profond, la flèche double, le contraste de la trajectoire et les panneaux contextuels. [Apple Plans](https://www.apple.com/maps/) inspire la priorité à la carte, [TomTom](https://help.tomtom.com/hc/en-gb/articles/30131620290834-Route-bar-symbols-on-your-device) la lecture des événements à venir et [HERE WeGo](https://help.here.com/faq/offline_maps) la distinction entre téléchargement et navigation intégrale hors ligne. Voir aussi [Google Maps, Waze, Sillaxe et les commandes vocales](GEMINI-AUTO.md). Le [cadre Android Auto](https://developer.android.com/training/cars/apps/navigation) réserve les modèles et certaines commandes à l’hôte. L’affichage dans le combiné Ford dépend du véhicule.

## Structure et migration

22 modules Gradle. L’application assemble les fonctionnalités avec Hilt. Les contrats et utilitaires JVM restent dans model et common. Le nouveau module JVM distribution porte le choix des versions, la sérialisation des manifestes, les empreintes et la politique des signataires. Le nom de package Kotlin existant est conservé. data fournit les adaptateurs HTTPS, PackageManager, PackageInstaller, préférences chiffrées du jeton, Room et cache. Le moteur navigation utilise routing, location, map et les fournisseurs de données. Le thème Compose et les composants partagés sont dans designsystem. Les bibliothèques natives de MapLibre restent livrées par Gradle dans l’APK. Aucun chargement de code externe ajouté.

Aucun changement de schéma Room. AMOLED utilise une valeur supplémentaire de la préférence de thème. La clé update.channel absente ou inconnue sélectionne Stable. La clé historique VOLT reste valide et désigne désormais la palette turquoise. La version d’essai utilise fr.roadly.debug et ne lit pas les données de fr.roadly. Elle remplace une ancienne installation d’essai de même signature. Faire un export des données depuis Réglages avant une migration réelle. Voir [limites de la sauvegarde](UPDATES.md). Pour restaurer le code, ouvrir un worktree séparé avec `git worktree add --detach ../Roadly303 restore/roadly-303`. Pour rétablir une version fonctionnelle en production, réappliquer les corrections inverses sur une nouvelle révision après contrôle des schémas, puis publier avec un code supérieur et la même clé. Aucun downgrade forcé.

## Modifications et limites

- Accueil avec recherche, planification et micro regroupés. Accès direct aux réglages. Le départ programmé conserve sa fiche. En préparation, le panneau défile indépendamment en portrait et le bouton de départ reste visible. Les contraintes ZFE et de batterie sortent du défilement horizontal.
- Graphisme partagé avec logo adaptatif, widget, lancement, jour, nuit solaire ou système, noir AMOLED, tons du tracé voiture, titres accessibles et boutons. Lisibilité des repères rapprochés améliorée par sélection prioritaire des dangers, description TalkBack intégrale. Le noir AMOLED concerne les surfaces de l’interface et ne transforme pas les tuiles en noir pur.
- Réglages regroupés avec index local insensible aux accents. La recherche porte sur les pages, leurs descriptions et des mots-clés. Les options historiques et les liens directs sont conservés.
- L’inventaire hors ligne distingue les téléchargements terminés, incomplets et inconnus. La suppression par carte demande confirmation et refuse une région en cours de chargement.
- Les couches carte évitent de réenvoyer les listes et flèches inchangées. L’initialisation de la vigilance est différée sur le fil d’E/S. Aucun gain de batterie déduit de ces changements.
- Les étapes, la météo, le coût estimatif, la recharge, le stationnement, le guidage vocal, les alertes, la récupération après interruption, les cartes de corridor et les raccourcis existaient déjà. Voir [trafic ouvert](TRAFIC.md) et [EcoSport](ECOSPORT-2018.md). La couverture des vitesses reste partielle. Aucun fournisseur payant, nouveau transfert de localisation ou service de synchronisation ajouté. Aucun écran supprimé. Les écrans secondaires héritent du thème, sans reconstruction individuelle exhaustive.

## Compilation et distribution

PowerShell 7.4+, JDK 21, Android SDK 36 et Build Tools 36.0.0, Git complet. Utiliser `./roadly.ps1 -Screenshots` pour la variante d’essai. Les sorties sont dans build/dist/<version>. Pour Robolectric hors ligne, définir ROADLY_ROBOLECTRIC_DIR sur le dossier local de JAR adaptés. Le cache de construction, le cache de configuration et les tâches parallèles existent déjà. Gradle résout les entrées modifiées. La signature officielle désactive le cache de configuration dans la commande de compilation de publication.

Pour les variantes officielles, installer aussi gh, Gitleaks et Python, puis configurer la signature selon [SIGNATURE.md](SIGNATURE.md) hors du dépôt. `./roadly.ps1 -Channel beta` produit le lot si le certificat est disponible. Les autres choix sont nightly et stable. L’ajout explicite de -Publish vise le dépôt public après contrôle de main et du contrôle check. Une seule publication par révision est recommandée, la promotion doit avoir un versionCode supérieur. Sans -Publish, aucune écriture GitHub. Le workflow distant release.yml reste disponible manuellement après intégration de cette branche. La CI de contrôle des PR et de main reste active. Les canaux de test utilisent les 20 dernières releases GitHub et les tags vX.Y.Z-beta ou vX.Y.Z-nightly marqués en préversion. Le retour sur Stable attend une version plus récente.

## Sécurité

Gitleaks a contrôlé l’historique avant modification (309 commits, aucune détection). Le contrôle des licences a recensé 186 artefacts, dont 178 Apache-2.0. Il ne constitue pas un audit de vulnérabilités des dépendances ni un avis juridique. Aucun secret ajouté. Revue des déclarations de localisation, service de guidage, notifications, installation et composants exportés. La sauvegarde système est désactivée. Les trajets exportés restent sensibles. Le magasin d’historique local doit être protégé par le verrouillage Android. Les fournisseurs de calcul et de recherche en ligne reçoivent les informations nécessaires aux requêtes. Voir [confidentialité](../PRIVACY.md).

Mise à jour officielle par HTTPS avec liste d’hôtes, taille bornée, SHA-256, identité du paquet, code de version, certificat épinglé, puis contrôle Android. Le certificat illisible bloque maintenant l’installation officielle. Le hash publié avec le fichier seul ne garantit pas sa provenance. La signature de production, la publication distante et le remplacement d’une installation officielle ne sont pas testés ici. Ne jamais déposer une clé dans le dépôt. La branche ne modifie aucun service de production.
