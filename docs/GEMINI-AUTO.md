# Gemini sur Android Auto et Ford SYNC 3

## Guidage et affichage derrière le volant

Roadly traite les demandes de navigation dans la session principale Android Auto. Une commande de navigation qui arrive sur le téléphone peut aussi rejoindre la session visible. Une simple recherche reste une recherche. Pour remplacer un trajet actif depuis une application du téléphone, confirmez le lieu dans la voiture. Les commandes de navigation de l’hôte suivent le chemin direct. Les homonymes restent à confirmer.

Dans **Réglages → Android Auto**, vérifiez le canal de réception de la dernière commande et les envois du guidage. Le canal ne révèle pas quelle application a émis la demande. Aucune adresse ne figure dans ces compteurs.

- Les indications classiques passent par NavigationManager et Trip. La prochaine manœuvre est envoyée en premier, suivie de la suivante lorsque sa distance est connue. La voiture peut en afficher une seule. Le rappel est rafraîchi même si le véhicule est immobile. En cas de refus des images, le mode simplifié conserve le type de virage, la rue et la distance.
- À partir du niveau 6 de l’API voiture, un hôte compatible peut demander une surface supplémentaire. Elle affiche la carte et le trajet sans commandes. Le diagnostic indique son raccordement. L’absence de cette surface ne permet pas de conclure à l’absence des flèches.
- Le bouton du volant relève du système. La comparaison à l’arrêt avec le micro Android Auto permet de distinguer un défaut de déclenchement de la voix d’une demande envoyée à un autre GPS.
- Le guidage 3D de l’écran central reprend le tracé lumineux, le repère avec anneau d’approche et les feux cartographiés. Les lentilles blanches ne donnent aucune information sur leur couleur réelle. Le survol accéléré avant départ reste sur téléphone.

## Essai à l’arrêt

1. Vérifier la présence de **Roadly** dans le lanceur Android Auto. La version officielle est `fr.roadly`. Roadly Essai est une installation séparée avec ses propres autorisations et favoris.
2. Sur le téléphone, ouvrir **Réglages → Android Auto → Commandes au volant** dans cette version. Effacer le résultat précédent si nécessaire. Sur l’écran central de la voiture, ouvrir Roadly en dernier. [Google précise que le dernier GPS lancé reçoit les demandes de navigation dans Android Auto](https://developer.android.com/training/cars/apps/navigation#default-navigation-car-app).
3. [Maintenir le bouton vocal du volant jusqu’au signal](https://support.google.com/androidauto/answer/6348334?hl=fr). Demander « Navigue vers » avec un numéro, une rue et une commune. Choisir une adresse publique locale facile à vérifier. Attendre la confirmation vocale ou l’apparition du guidage avant tout départ.
4. Redemander une autre destination. Le trajet précédent est remplacé seulement après calcul. Essayer aussi une étape pendant le guidage, puis l’arrêt. À l’arrêt, contrôler le diagnostic après chaque essai.

| Résultat dans Roadly | Interprétation et vérification |
|---|---|
| Aucune commande reçue | Aucun envoi observé dans cette session. Vérifier le GPS lancé en dernier, le bon paquet et l’activation de Gemini. Comparer avec le micro Android Auto sur l’écran central. |
| Recherche reçue | Android Auto a demandé une recherche. Essayer « Navigue vers » au lieu de « Cherche ». |
| Choix nécessaire | Confirmer la commune et le numéro. Roadly ne sélectionne pas automatiquement le premier homonyme. |
| Attente GPS | Vérifier l’autorisation de localisation et la disponibilité d’une position en extérieur. |
| Échec | Vérifier la connexion, les fournisseurs de géocodage et le routeur. Un échec ne prouve pas une défaillance du bouton du volant. |
| Guidage lancé | Roadly a reçu une demande et a activé le guidage. Vérifier séparément la carte centrale et le rappel de direction derrière le volant. |

La dernière opération est conservée en mémoire, sans le texte dicté ni la destination dans le diagnostic. Ce statut ne permet pas de reconnaître l’émetteur d’une commande. Les adresses envoyées aux fournisseurs de géocodage et d’itinéraires suivent les règles de confidentialité de Roadly. L’application n’intercepte pas le bouton du volant et ne lit pas l’audio de Gemini.

## Comportement implémenté

La [documentation Google des commandes de navigation](https://developer.android.com/develop/devices/assistant/intents-assistant-nav-app) distingue lancement d’un trajet, recherche et action. Le service traite ces demandes au démarrage et pendant une session active.

- `androidx.car.app.action.NAVIGATE` et `geo:` acceptent coordonnées, libellé et adresse. Une correspondance textuelle stricte, un favori enregistré ou des coordonnées permettent le départ direct. Une recherche incertaine propose les réponses à l’écran. La dernière destination demandée annule la résolution de la précédente.
- `intent=add_a_stop` place l’arrêt en premier et conserve la destination. Les paramètres `avoid=t`, `h`, `f` concernent respectivement les péages, les autoroutes et les ferries. Ils peuvent se combiner. Les modes de déplacement incompatibles ne déclenchent pas une route automobile.
- `android.intent.action.VIEW` avec `geo:0,0?q=…` reste une recherche. Les actions `geo.action:` prises en charge sont `mute`, `unmute`, `follow_mode`, `exit_navigation`, `eta`, `query_destination`, `query_current_road`, `query_next_turn`, `distance_to_destination`, `distance_to_next_turn`, `time_to_destination`, `time_to_next_turn`, `show_traffic` et `hide_traffic`. Pour les autres, Roadly indique la limite. Aucun partage supplémentaire de métadonnées vocales avec Gemini n’est activé.

## Comparaison des parcours

Comparaison documentaire au 17 décembre 2026. Aucune mesure comparative en conditions de circulation n’a été effectuée.

| Référence | Parcours documenté | Choix retenu ou limite pour Roadly |
|---|---|---|
| [Google Maps](https://support.google.com/maps/answer/6041199?hl=fr) | Gemini peut aider pendant le guidage, notamment pour ajouter une étape. | Conserver la destination finale lors d’une demande d’étape et distinguer celle-ci du remplacement du trajet. |
| [Waze](https://support.google.com/waze/answer/15113302?hl=fr) | Navigation vocale et lieux enregistrés sur Android Auto. | Réutiliser domicile et travail. En leur absence, indiquer le favori à définir. |
| [Sillaxe](https://play.google.com/store/apps/details?id=app.sillaxe) | Android Auto, assistant vocal et indications sur les combinés compatibles. | Séparer le diagnostic de réception de la commande et celui de transmission des directions. |
| [Sygic](https://help.sygic.com/hc/en-us/articles/16852998947858-Sygic-on-Android-Auto-is-not-working) | Dépannage de la présence du GPS dans le lanceur et de la connexion. | Nom distinct pour le paquet d’essai et vérification du GPS effectivement ouvert. |

## Validation et limites

Les tests de session injectent les demandes Android dans le service simulé. Le test d’interface rend le diagnostic en 360 dp avec le texte à 130 % et vérifie le bouton d’effacement. Le panneau de trafic a un interrupteur avec libellé et une cible d’au moins 48 dp. Les rendus simulés ne vérifient ni TalkBack sur téléphone, ni la reconnaissance vocale, ni le choix du GPS par Gemini, ni le matériel Ford.

[Les essais en véhicule peuvent exiger une installation de confiance](https://developer.android.com/training/cars/testing). Si la version d’essai n’apparaît pas dans Android Auto après installation de l’APK, la voie prise en charge est le partage interne ou une piste de test Google Play. Une commande envoyée directement à l’activité du téléphone ne valide pas le service Android Auto.

## Contrôle après la 0.1.313

Sur Android 14 émulé, la version officielle 313 répondait à VIEW mais aucune activité ne répondait aux deux actions NAVIGATE. Les filtres geo de MainActivity permettent à Android de trouver Roadly. La session Android Auto traite la demande de guidage dans onCreateScreen et onNewIntent. Sur le téléphone seul, une demande externe conserve la confirmation avant départ. Une recherche VIEW reste une recherche.

Pour reproduire le contrôle sans démarrer de guidage, exécuter sur un appareil de test avec ADB.

```sh
adb shell cmd package resolve-activity --brief -a androidx.car.app.action.NAVIGATE -d 'geo:0,0?q=Toulouse' -p fr.roadly
adb shell cmd package resolve-activity --brief -a android.intent.action.NAVIGATE -d 'geo:0,0?q=Toulouse' -p fr.roadly
```

Le résultat attendu est MainActivity dans les deux cas. En essai local, le guidage simulé à Toulouse a affiché rue Lafayette à 40 m et la notification système de navigation contenait androidx.car.app.EXTENSIONS. Cette extension concerne le rappel Android Auto. Le combiné utilise les métadonnées envoyées par NavigationManager.updateTrip. La prochaine étape contient aussi le temps estimé. Une nouvelle position peut renouveler le résumé inchangé après dix secondes. Le retour de session force le renvoi. La perte de GPS retire la flèche.

À l’arrêt dans la Ford, comparer un départ manuel et un départ demandé au volant vers la même adresse. Garder la même connexion et le même écran du combiné que pour Sillaxe. Dans Réglages → Android Auto, relever le résultat de la commande et les compteurs d’envois et d’interruptions. Ils restent en mémoire jusqu’à la prochaine session ou la fermeture du processus, sans adresse. Un envoi compte un appel revenu sans exception, pas une confirmation de rendu par SYNC. Le micro du système, le bouton du volant et l’afficheur Ford restent à tester sur le véhicule.

Références Google [déclaration des commandes](https://developer.android.com/develop/devices/assistant/intents-assistant-nav-app) et [guidage Android Auto](https://developer.android.com/training/cars/apps/navigation).

## Essai comparatif sur EcoSport 2018

À l’arrêt, lancer le guidage vers une adresse publique. Dans Réglages → Android Auto, essayer Standard, Ford SYNC 3, Minimal puis Flèche et mètres. Standard transmet jusqu’à deux manœuvres, les images et les voies disponibles. Ford conserve une seule manœuvre avec rue et distance en mètres. Minimal réduit encore le résumé. Flèche et mètres propose une seule manœuvre avec pictogramme, rue et distance entière, sans voies. Vérifier la flèche et la distance sur le combiné à chaque essai. Revenir au profil qui fonctionne et vérifier après reconnexion.

Comparer sur le même trajet les deux réglages, puis débrancher et rebrancher à l’arrêt. Relever les compteurs avant chaque déconnexion. Une surface secondaire absente ne permet pas de conclure à l’absence de flèches. L’hôte reste responsable de l’affichage. Ce profil est expérimental et ne reprogramme aucun module Ford.

Les commandes « Quelle voie prendre ? », « Suis-je en avance ? », « Ajoute une boulangerie sur ma route », « Trouve-moi une station-service sur mon trajet » et « Parking à l’arrivée » utilisent le micro interne de Roadly. La recherche suggère un lieu près du trajet ou de la destination. Dire « Confirme l’étape » dans les 45 secondes pour l’ajouter. Une nouvelle commande, un changement de trajet ou le dépassement du lieu invalide la proposition. Les services de recherche ne garantissent ni le côté de chaussée ni l’ouverture. Gemini choisit les instructions qu’il transmet aux applications de navigation.

L’option OBD2 se teste moteur à l’arrêt ou véhicule immobilisé selon les consignes du fabricant de l’adaptateur. Sélectionner uniquement un adaptateur ELM327 Bluetooth classique déjà associé. Roadly lit les paramètres disponibles (régime, température, tension, niveau et débit de carburant, vitesse), puis demande les codes défaut enregistrés avant de fermer la connexion. Les réponses multitrames ne sont pas interprétées. Aucune commande d’effacement. Les adaptateurs BLE et les commandes de maintenance ne sont pas pris en charge.

## Contrôle après reconnexion

Effectuer les manipulations à l’arrêt. Ouvrir Roadly dans Android Auto, puis demander « Navigue vers » avec une adresse complète et unique. Comparer le résultat avec la même demande depuis le microphone à l’écran. « Itinéraire vers » peut demander un aperçu (intent=directions) qui attend le choix d’un trajet. Une demande explicite VIEW avec intent=navigation ou add_a_stop reçue par le téléphone peut rejoindre la session visible. Une simple recherche ne déclenche aucun guidage.

En guidage avec GPS disponible, ouvrir **Réglages → Android Auto → Renvoyer la manœuvre**. Observer le compteur des envois et la flèche derrière le volant. Essayer aussi **Ford SYNC 3** pour transmettre une seule étape en mètres entiers sans image. Une session remplacée ne peut plus arrêter le guidage de la nouvelle. Le compteur indique une transmission à l’hôte, jamais une confirmation Ford. Le bouton physique et le choix du fournisseur restent gérés par le système.

### Essai comparatif sur EcoSport 2018

1. Relever les versions de SYNC et Android Auto. À l’arrêt, démarrer Roadly sur l’écran central et effacer le journal. Lancer un trajet manuellement puis noter les indications réellement visibles derrière le volant.
2. Arrêter ce trajet. Appuyer sur la commande vocale et demander « Navigue vers la gare de Toulouse Matabiau avec Roadly ». Vérifier le nom de l’application ouverte, la destination reçue et le démarrage effectif du guidage.
3. En cas d’écart, exporter les événements avant de fermer Roadly. Un envoi enregistré ne prouve pas l’affichage. Si aucune demande ne parvient à Roadly, contrôler le fournisseur choisi par Android Auto. Refaire le même trajet avec Sillaxe dans les mêmes conditions, une seule navigation à la fois.

### Distinguer une panne de commande d’une panne d’affichage

Ouvrir Roadly en dernier dans le lanceur Android Auto et garder la voiture immobilisée. Utiliser une adresse publique et comparer le bouton du volant au micro de l’écran central. La mention « Entrée assistant déclarée » signifie que la requête contenait le paramètre correspondant. Elle ne permet pas d’authentifier Gemini.

| Observation | Vérification suivante |
| --- | --- |
| Aucune entrée dans les deux cas | Vérifier le GPS ouvert par Android Auto et que Roadly figure dans le lanceur. |
| Le micro fonctionne, le volant ne transmet rien | Vérifier si le bouton lance la voix de SYNC ou l’assistant du téléphone. |
| Demande reçue, choix proposé | Contrôler les homonymes, le numéro de rue et la ville. |
| Guidage démarré, flèche absente | Essayer les profils puis Renvoyer la manœuvre. Si nécessaire, utiliser Resynchroniser le combiné. |
| La notification évolue mais aucune flèche au combiné | Relever la version de SYNC et le profil, puis partager le diagnostic depuis les réglages. |

La resynchronisation annonce une fin puis un nouveau début de navigation à Android Auto et republie le trajet actif. Elle conserve le calcul et les étapes dans Roadly. La notification affiche la direction quand le type le permet, et reprend le symbole neutre pendant un recalcul ou une perte du GPS. Aucun de ces canaux ne confirme ce que SYNC a affiché.

[Navigation et combiné Android Auto](https://developer.android.com/training/cars/apps/navigation) · [Formats de demande de l’assistant](https://developer.android.com/develop/devices/assistant/intents-assistant-nav-app)

### Horizon 3.0

Dans les réglages Android Auto, renseignez manuellement la version SYNC si vous la connaissez. Démarrez un guidage à l’arrêt. La calibration demande votre confirmation visuelle pour chaque profil. Une indication absente passe au prochain profil non testé. La confirmation reste locale et peut être effacée. Une version différente efface les résultats de calibration.

Quand Android Auto transmet la phrase sous forme de demande de navigation à la session, Roadly reconnaît aussi « Quel est le retard », « Coupe le son », « Remets le son », « Évite les bouchons », « Parking à destination » et « Trouve-moi une station moins chère ». Les résultats de recherche sont à choisir sur l’écran central. Un parking remplace la destination, une station devient une étape si un trajet est en cours. Les prix de moins de sept jours sont triés pour le carburant du profil. La commande de détour indique le gain d’une offre déjà disponible, à confirmer sur l’écran.

Un assistant peut répondre lui-même ou adresser une autre application. Aucun test logiciel ne prouve quel message le bouton physique enverra ni quelles informations le combiné affichera.

## Essai ciblé 3.0.2 sur EcoSport 2018

À l’arrêt, lancer Roadly en dernier dans Android Auto et demander « Navigue vers [adresse complète] ». Vérifier le journal des commandes sur le téléphone. Si rien n’arrive, refaire l’essai depuis le micro Android Auto puis depuis la recherche de Roadly. Comparer les trois résultats. Roadly ne peut ni capter directement le bouton Ford ni imposer le GPS choisi par Gemini. La session secondaire relaie les demandes NAVIGATE à la session principale active. Les commandes reçues hors session ne sont pas rejouées.

Pendant le guidage, essayer « À quelle heure on arrive ? » ou « Quelle est la prochaine manœuvre ? ». Les réponses apparaissent sur l’écran central quand la demande est transmise. Les actions de trafic masquent ou rétablissent la coloration sur la carte, sans modifier le calcul. Le partage vocal natif du statut n’est pas activé sur Android Auto projeté.

Tester ensuite le même trajet avec le profil Ford puis le profil flèche. Pour un départ ou une consigne rectiligne neutre de 120 m maximum, sans voie ni sortie signalée, ces modes peuvent anticiper une décision située à 250 m maximum, distance cumulée comprise. Les profils standard et minimal gardent la consigne d’origine. Un repli après refus d’image est indiqué au journal et réinitialisé au changement de profil. Relever séparément la commande reçue, le paquet transmis et la flèche réellement visible. Une transmission réussie ne confirme pas le dernier point.

## Immersion 4.0 • Banc de test EcoSport

À l’arrêt, relever la version dans les paramètres de SYNC et la saisir dans Roadly. La version est déclarative. Aucun accès aux calculateurs Ford n’est nécessaire. Dans le diagnostic, comparer les six dernières manœuvres distinctes et la distance au premier envoi à la consigne visible. Un paquet accepté par Android Auto ne confirme pas le rendu. Une interruption persistante provoque une tentative automatique de reprise au plus une fois par minute tant que le guidage reste actif.

### Sur le PC

1. Installer le Desktop Head Unit dans Android SDK Manager et activer le serveur de l’unité principale dans les options développeur Android Auto du téléphone de test. Brancher en USB, autoriser ADB et relever son numéro avec `adb devices`.
2. Depuis PowerShell, exécuter `./tools/ford.ps1 -CheckOnly`, puis `./tools/ford.ps1 -Serial NUMERO`. Le premier scénario reproduit un écran 800 × 480 et les indications élémentaires du combiné.
3. Fermer puis relancer avec `-Map` pour ajouter le scénario carte secondaire. Les deux sorties ont des capacités distinctes. Les dimensions du test sont un exemple.
4. En guidage, essayer la loupe, puis la dictée si proposée par l’hôte. Vérifier « Ajoute un arrêt à la boulangerie », « Évite les péages », « Affiche le trajet complet » et « Arrête le guidage ». L’aperçu revient au suivi après 8,5 secondes ou plus tôt à l’approche d’une décision. Une préférence d’évitement demandée pendant le trajet ne change pas les réglages permanents.
5. Contrôler une séquence de virages, une sortie de rond-point puis la perte et la reprise GPS. Noter les écarts entre indications reçues et affichées. Refaire le même parcours sur Ford avec un passager chargé des observations, puis avec Sillaxe. Tester séparément micro Android Auto et bouton du volant.

Les essais logiciels ne reproduisent pas le firmware SYNC ni la sélection de l’application par Gemini.

## Essai 4.0.2 sur EcoSport 2018

À l’arrêt, ouvrez Roadly sur Android Auto en dernier, puis choisissez **Réglages → Android Auto → Ford EcoSport · SYNC → SYNC · enchaînement** sur le téléphone. Reconnectez Android Auto. Le profil enregistré s’applique dès le premier envoi. Il transmet jusqu’à deux manœuvres en mètres avec pictogrammes, sans schéma de voies. L’angle de sortie du giratoire est calculé si les caps sont connus.

1. Essayez le micro de l’écran, puis le bouton du volant avec la même demande, par exemple « Lance le guidage vers dix rue de la Paix à Paris sans péages avec Roadly ». Vérifiez le lieu proposé. Une recherche seule doit laisser le guidage en cours accessible avec Retour.
2. Comparez les compteurs avant et après chaque essai. Si rien ne change, vérifiez quel GPS s’est ouvert. Roadly ne peut pas intercepter une demande remise à une autre application.
3. En cas de guidage actif sans flèche, comparez sur le même trajet les profils **SYNC · enchaînement** et **Ford SYNC 3**, puis les autres profils. Confirmez uniquement les flèches vues derrière le volant. Le journal décrit les envois à Android Auto et ne reçoit aucune preuve d’affichage du combiné.

## Reprise des commandes et du combiné en 4.0.4

Pendant les cinq premières secondes où la carte est masquée, une demande NAVIGATE marquée « entry=assistant » reçue sur le téléphone peut attendre le retour de la même session, pendant cinq secondes au maximum. Seule la dernière est conservée en mémoire. Un arrêt de navigation par l’hôte, la destruction ou le remplacement de session annulent l’attente. Le marqueur assistant ne prouve pas l’identité de l’émetteur. Une destination de remplacement venant du téléphone reste à confirmer.

Lors du raccordement de la surface secondaire, Roadly renvoie la manœuvre en cours, même à l’arrêt. Cette surface est facultative. Les flèches simples peuvent fonctionner indépendamment. Un appui sur le bandeau de guidage Android Auto permet de revenir à la carte et de renvoyer les consignes. Un refus des images suivi d’une reprise automatique conserve le format allégé.

### Diagnostic comparatif EcoSport 2018, véhicule stationné

- Ouvrir Roadly en dernier dans Android Auto. Sur un même trajet test, comparer le micro à l’écran et le bouton vocal du volant. Après chaque essai, relever dans Réglages → Android Auto le canal, la demande reçue, les éventuels arrêts demandés par l’hôte et le nombre d’envois. Une commande expirée indique que la carte est restée masquée trop longtemps.
- Si le compteur des envois augmente sans flèche, essayer le profil Ford SYNC 3, puis SYNC · enchaînement. Comparer avec Sillaxe sur le même trajet et la même connexion. Noter la version SYNC et le résultat réellement visible au combiné pour chaque profil.
- Si aucune demande ne parvient à Roadly, noter le GPS ouvert et le mode de déclenchement. Le journal de Roadly ne peut pas identifier une demande remise à une autre application.
