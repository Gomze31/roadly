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

## Validation locale · 0.1.308-essai

Le paquet issu du commit a62b0d2 est signé avec le certificat de débogage Android. L’empreinte SHA-256 du fichier est `c87a67ab9cf360967089cb2f99af438b77fc47bb4c148d5ea0c99e6fd8d7b59e`. Gitleaks après les modifications applicatives a parcouru 313 commits sans détection. La tentative contrôlée de lancer la publication en mode trial est refusée avant tout accès distant.

Les XML JUnit de Gradle comptent 1 948 tests réussis, 9 ignorés et aucun échec. Les cas ignorés sont répartis entre TrafficFullFeedTest, ZfeRulesTest, SearchLiveTest, ChargersAlongRouteLiveTest, FuelAlongRouteLiveTest, RouteAttributesLiveTest, ClosureAvoidanceLiveTest et ValhallaTollsLiveTest. Les tests incluent les décisions de permission, l’arrêt des abonnements GPS, la restauration du guidage, le recalcul, le trafic, les sauvegardes, les erreurs réseau et d’installation, les signatures et les composants Compose. 26 PNG de scénarios de test sont générés par Robolectric. Les tuiles MapLibre natives ne sont pas rendues dans ces images. Les données de ces scénarios sont fictives.

Sur un premier émulateur Android 14 sans Play Services, refus puis autorisation de la localisation, recherche « amoled », ouverture des réglages et sélection du thème. Les essais ont révélé un sous-titre fixe, une rangée de couleurs tronquée et l’absence de position en l’absence du service Google. Les corrections font partie de la 307. Le nouveau flux de localisation utilise le fournisseur Android quand Google est absent ou refuse l’abonnement. Un appareil sans autorisation précise ne tente pas le fournisseur GPS natif. Aucun point de test n’est intégré à la version distribuée.

### Protocole de mesure

Android 14 x86_64, profil Pixel 5, rendu logiciel, APK debug séparé. Commande `./tools/measure-next.ps1 -Apk <chemin> -Serial <émulateur>`. Six démarrages du processus par version. Médiane des cinq derniers TotalTime et de la mémoire PSS relevée deux secondes après chaque démarrage. Il s’agit du premier affichage de l’accueil de configuration, pas du délai d’obtention de la position ni du chargement complet des tuiles. La charge du PC et les caches de l’émulateur varient. La première série a donné 2 234 ms sur la 303 et 2 847 puis 2 831 ms sur la 305. D’où la seconde comparaison sur un nouvel émulateur.

| Version | Temps médian en ms | PSS médiane en Kio | Temps bruts en ms |
|---|---:|---:|---|
| 303 | 3281 | 215475 | 4763, 3906, 3477, 3088, 3281, 2887 |
| 307 | 3809 | 209795 | 3649, 4160, 3788, 3773, 3960, 3809 |
| 308 | 2652 | 194348 | 2618, 2922, 2652, 2262, 2894, 2255 |

La 303 et la 307 ont été mesurées successivement sur RoadlyBench34. La 308 diffère le chargement de la carte pendant la configuration et a été mesurée sur RoadlyFinal34, émulateur neuf de même profil. Les écarts ne peuvent pas être attribués à une seule modification. Les APK d’essai passent de 133 637 542 à 133 719 698 octets. Les trois bibliothèques natives arm64 de la référence incluent MapLibre (13 097 992 octets pour libmaplibre.so).

Gradle indique 1 min 08 s pour les tests, les rendus et la construction incrémentale de la 308 avec 71 tâches exécutées sur 658. La seconde exécution de Gradle indique 3 s, 658 tâches à jour, empreinte APK identique. Ces durées excluent les autres commandes du script. Le temps de compilation initiale à froid reste à mesurer.

La 308 a passé sur émulateur le parcours de configuration, la transition vers la carte, le géocodage de la position de test à Toulouse, la recherche des réglages, la consultation de Nightly sans publication disponible et l’ouverture de la planification. La variante d’essai désactive l’installation des mises à jour officielles. Les tests de coupure et de guidage ci-dessous concernent la révision 307. La galerie HTML autonome distingue les deux versions et les rendus Robolectric.

### Parcours sur émulateur

Sur la 307, à partir de coordonnées simulées près de la rue Ernest Roschach à Toulouse, le géocodage a renvoyé une adresse, la recherche « Gare Matabiau » a retourné des propositions et le calcul en ligne a indiqué 9 min pour 2,1 km. Après acceptation des notifications et de l’avertissement d’économie de batterie, l’écran de conduite indiquait la rue Lafayette à 40 m. La voix française était indisponible sur cet Android sans Google Play. Le trafic était indisponible pour ce trajet. Absence de réseau par mode avion vérifiée avec dumpsys et localisation désactivée. Le guidage a gardé le trajet et signalé la perte GPS. Après réactivation, les nouvelles positions ont fait disparaître l’alerte. Après am force-stop, une proposition de reprise vers Matabiau était visible. Le filtre des réglages a ouvert les mises à jour et la consultation réelle de Nightly a affiché l’absence de publication correspondante. Le mode AMOLED a été appliqué puis le mode clair, avec les sept teintes accessibles.

### Limites et prochaines étapes

1. Tester sur le téléphone physique les traductions, contrastes sous le soleil, TalkBack, vitesses, débit réseau, batterie sur 60 minutes et fluidité en navigation. Mesurer aussi le démarrage du guidage après configuration. Confronter les manœuvres, l’affichage du combiné et Gemini aux capacités du SYNC 3, véhicule à l’arrêt avant essai sur route.
2. Confirmer les migrations sur une copie de données de production, la suppression d’une région hors ligne, l’interruption d’un téléchargement réel et la reprise. Vérifier la signature officielle et la distribution en préversion sur un appareil dédié. Aucun résultat de production ne découle d’un essai debug.
3. Extraire progressivement le stockage, le trafic et les notifications des modules les plus chargés. Mesurer le coût d’une carte hors ligne plus large avant d’envisager du calcul embarqué. Évaluer les licences des données et la couverture de chaque nouvelle zone. Pas de synchronisation distante sans service explicitement choisi.
## Distribution locale avec signature protégée

À partir de cette révision, le PC produit aussi les APK officiels. La commande PowerShell 7.4 `./roadly.ps1 -Channel stable -Prepare` vérifie le commit de main, le contrôle GitHub check, les licences et les tests. Elle compile avec Gradle sur le PC. Sans clé locale, le script transmet l’APK non signé dans un brouillon GitHub temporaire. Le workflow release.yml vérifie le propriétaire, la référence, le paquet, le numéro de version et l’empreinte du fichier. Le job isolé de signature conserve la clé dans l’environnement release. Aucun code Gradle ne s’exécute dans le workflow de signature. Le script rapatrie et contrôle le résultat puis retire le brouillon de transfert. La CI indépendante continue à exécuter les tests.

Pour une diffusion automatique depuis la même commande, remplacer -Prepare par -Publish après qualification. Pour diffuser strictement le binaire testé après -Prepare, utiliser gh release create avec le tag de version, le commit préparé, le fichier signé, le manifeste update.json et les sommes SHA-256 du lot. Les préversions doivent être marquées --prerelease. Une version stable marquée --latest est visible dans Roadly 0.1.303. Aucun APK fr.roadly.debug ne doit être publié.

## Journal de bord et diagnostic après la 311

La version 311 sert de point de restauration du code. Le schéma Room, les préférences et le format CSV restent identiques. La lecture écarte les coordonnées hors limites et les temps négatifs sans réécrire les enregistrements. Le traitement des traces est isolé dans TripPointsCodec. La relecture trie une fois les points en arrière-plan puis utilise une recherche dichotomique. Sur 10 000 points triés, la recherche demande au plus 14 comparaisons de temps contre 10 000 dans le pire cas précédent. Ce décompte ne mesure ni les images par seconde ni la consommation.

- Historique. Les résumés sont indexés en mémoire par destination sans accents. Le filtre du mois et le mode de déplacement se combinent avec la recherche. Les statistiques concernent la sélection. La liste compose les lignes visibles à la demande. Une confirmation précède la suppression.
- Profil. Les prochains trophées apparaissent en premier avec leur progression accessible. Le classement reste réservé aux serveurs configurés.
- Carnet et alertes. Deux sélecteurs donnent accès à l’entretien et aux pleins, aux alertes et à la base locale. La boutique indisponible et le fil de demandes fictif disparaissent.
- Assistance. Les réglages de localisation, de réseau et de notifications peuvent être ouverts directement. Le diagnostic reste local. Le texte relu est transmis au sélecteur Android sur demande. Le modèle et la version Android sont facultatifs. Aucun historique de déplacements n’est joint.
- Trafic. Le détail additionne les portions renseignées dans les 30 prochains kilomètres, bornées à la destination. Il exclut les lacunes et les recouvrements comptés deux fois. La couverture dépend des flux ouverts disponibles.
- Qualification locale. Sur Android 14 émulé, deux trajets synthétiques dans la variante de test ont permis de vérifier la recherche de Nîmes sans accent, le bilan filtré et la relecture à vitesse ×8. La suite locale avec captures a donné 1 958 réussites et 9 tests ignorés. Les tests de conduite physique, du combiné et du bouton Gemini restent nécessaires.
