# Confidentialité

Ce document décrit ce que fait l'application Roadly telle qu'elle est publiée par le projet. Une version modifiée par un
tiers peut se comporter autrement.

## En bref

- Roadly n'a **pas de compte**, pas de publicité, pas d'outil d'analyse ni de mesure d'audience.
- Le projet n'exploite **aucun serveur** qui recevrait vos données. Il n'y a pas de « serveur Roadly ».
- Favoris, trajets, véhicule et réglages restent **sur le téléphone**.
- Votre position n'est envoyée qu'aux services nécessaires à la fonction en cours, au moment où elle sert. Ces services
  sont des tiers : ils voient votre adresse IP et appliquent leur propre politique.

## Ce qui reste sur le téléphone

| Donnée | Où | Remarque |
|---|---|---|
| Favoris, domicile, travail, recherches récentes | base locale | exportables (Réglages › Données › Sauvegarde) pour les favoris |
| Trajets et leur tracé | base locale | exportables ; un trajet en cours est aussi sauvegardé dans un fichier local pour survivre à un arrêt de l'application |
| Véhicule, fiches trottinette, réglages | base et préférences locales | |
| Guidage préparé | fichier privé hors sauvegarde Android | Un seul tracé, ses instructions, le profil et les préférences sur demande. Utilisable 48 heures puis supprimé à la prochaine tentative de lecture, au remplacement ou dans Réglages → Données. |
| OBD2 facultatif | mémoire temporaire | Liste des appareils Bluetooth associés sur demande, régime moteur, température du liquide de refroidissement, tension, niveau et débit de carburant, vitesse et codes défaut disponibles. Dix relevés au maximum dans le panneau. Sur demande, le comparateur peut utiliser une estimation locale d’autonomie pendant 30 minutes. La recherche de stations interroge le fournisseur de prix autour d’un point de la route. Aucun relevé moteur ne lui est envoyé. |
| Personnalisation | téléphone | Les réglages du véhicule, sa plaque fictive et la capacité du réservoir restent locaux. |
| Diagnostic Android Auto | mémoire temporaire | La version de SYNC saisie et vos confirmations restent sur le téléphone. Les 32 derniers événements peuvent être exportés à votre initiative. |
| Adresses hors ligne | téléphone | Le téléchargement demande le fichier du département à adresse.data.gouv.fr. Les adresses indexées restent sur le téléphone jusqu’à suppression. |
| Photo du stationnement | préférences privées | Sur demande, l’appareil photo renvoie une vignette. Roadly la réencode en JPEG et la supprime au changement de place, à la suppression de la photo ou à l’oubli du véhicule. |
| Réseau routier | stockage privé hors sauvegarde | Sur demande, brouter.de reçoit une requête pour la zone de 5° choisie et voit votre adresse IP. Suppression par zone dans Réglages → Données. |
| Calcul local | moteur BRouter intégré | Le calcul sur les zones installées reste sur le téléphone. Si le calcul interne échoue, le bouton de calcul local sur le téléphone peut transmettre les deux points à l’application BRouter installée. |
| Suivi familial facultatif | serveur communautaire configuré | Pendant 30 minutes maximum, toutes les 30 secondes, coordonnées arrondies à 0,001°, arrivée estimée et codes aléatoires. Le serveur voit votre adresse IP. Quiconque possède le code de lecture peut suivre la position. La dernière position remplace la précédente, expire en lecture après 90 secondes et est supprimée sur demande à l’arrêt du partage si le serveur reste accessible. La purge physique dépend du serveur. |
| Écran passager | partage à votre initiative | Le destinataire choisi reçoit une position ponctuelle et les informations du trajet indiquées dans le message. Aucun suivi continu par ce partage. |
| Reprise hors connexion | fichier privé hors sauvegarde Android | tracé, instructions, profil et préférences du guidage actif. Effacement demandé à l’arrêt, à l’arrivée ou à l’abandon. Reprise limitée à six heures. |
| Durée habituelle | calcul en mémoire sur l’historique local des 90 derniers jours | aucune transmission ni nouveau fichier |
| Dernière destination guidée | préférences locales | sert à proposer « Reprendre le guidage » |
| Proches à appeler (nom et numéro, quatre au plus) | préférences locales | ceux que vous choisissez vous-même ; jamais envoyés, Roadly ne passe pas l'appel |
| Jeton GitHub (facultatif, dépôt privé) | chiffré par le Keystore Android | envoyé seulement à `api.github.com` |

La sauvegarde Android et le transfert d'appareil à appareil sont désactivés pour Roadly : ces données ne partent ni vers
Google ni vers un autre téléphone. Conséquence : **désinstaller Roadly les efface**. Exportez-les avant.

Les journaux de l'application (journal système d'Android, lisible seulement avec un outil de développement) ne contiennent
ni position, ni adresse, ni nom de rue, ni jeton. Pendant un guidage, ils contiennent le type de la prochaine manœuvre, sa
distance et la vitesse.

## Ce qui est envoyé, à qui, et quand

| Service | Ce qu'il reçoit | Quand |
|---|---|---|
| Valhalla (serveur public de FOSSGIS par défaut) | départ, arrivée, arrêts ; puis la géométrie du tracé | calcul et recalcul d'itinéraire |
| Base Adresse Nationale (Géoplateforme IGN), Photon (Komoot) | texte recherché, position approximative pour trier | recherche |
| OpenFreeMap | tuiles de la zone affichée | carte |
| IGN Géoplateforme | tuiles de la zone affichée | vue photos aériennes, si activée |
| Overpass (OpenStreetMap) | identifiants des voies du tracé | ralentisseurs ; mode trottinette |
| Open-Meteo | dernière position connue | pluie, température |
| Prix des carburants (data.economie.gouv.fr) | cercles autour de soi ou le long du tracé | stations-service |
| Base nationale des points de recharge (data.gouv.fr) | zones le long du tracé | bornes rapides (voiture électrique) |
| Bison Futé, base des ZFE | fichiers nationaux téléchargés | incidents, ZFE |
| Rennes Métropole, Bordeaux Métropole, Nantes Métropole, Eurométropole de Strasbourg | adresse IP et métropole concernée, téléchargement de son flux complet sans transmettre le tracé | circulation urbaine |
| Bison Futé QTV | fichier national de vitesses moyennes, sans coordonnées du véhicule | retard estimé |
| Convoi facultatif | code du groupe, identifiant aléatoire par participation, message prédéfini et adresse IP auprès du serveur communautaire configuré | pas de position ni d’identité civile. Messages consultables pendant six heures, purgés au prochain envoi. Toute personne ayant le code peut participer. |
| Bison Futé Traficolor | adresse IP et flux régionaux demandés selon les tronçons traversés. Les coordonnées et le tracé restent sur le téléphone pour cette comparaison | circulation mesurée pendant le guidage et comparaison des variantes |
| GitHub | rien de votre position ; votre adresse IP | recherche et téléchargement des mises à jour |
| Service communautaire | position d'un signalement, zone de 0,1° autour de soi, identifiant d'appareil aléatoire | **seulement si vous le configurez** ; aucun n'est configuré par défaut |

Chaque requête révèle votre adresse IP au service contacté. Le projet ne contrôle ni leurs journaux ni leur durée de
conservation : voir la politique de chacun, liée depuis [`docs/SERVICES.md`](docs/SERVICES.md).

Pour réduire ce qui sort du téléphone : Réglages › Fournisseurs permet de pointer vers vos propres serveurs (Valhalla,
Photon, Overpass), et chaque fonction optionnelle (photos aériennes, ralentisseurs, météo, communauté) se désactive.

## Autorisations Android

| Autorisation | Pourquoi |
|---|---|
| Position précise et approximative | vous situer et vous guider |
| Service de premier plan (localisation) | continuer le guidage écran éteint ; une notification reste affichée |
| Notifications | notification du guidage |
| Internet, état du réseau | services ci-dessus |
| Installer des applications | mise à jour intégrée ; Android demande votre accord |
| Android Auto | affichage sur l'écran de la voiture |

Roadly ne demande pas la position « en arrière-plan » : hors guidage ou conduite libre, il ne lit pas votre position.
Il n'a pas l'autorisation du micro : la recherche et les commandes vocales ouvrent la reconnaissance vocale du téléphone,
qui traite la voix selon ses propres réglages et rend seulement le texte. Il n'a pas l'autorisation de lire vos contacts :
pour « Appeler un proche », le sélecteur de contacts d'Android lui remet la seule fiche que vous choisissez. Il n'a pas non
plus celle d'appeler : il ouvre le téléphone avec le numéro composé, et c'est vous qui lancez l'appel. Il n'accède pas aux
fichiers hors de ceux que vous choisissez pour une sauvegarde.

## Composant de Google

La position est fournie par les services Google Play du téléphone (bibliothèque non libre, voir
[`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md)). Roadly n'envoie rien à Google par lui-même ; le traitement de la
position par les services Google Play dépend des réglages de votre appareil.

## Vos droits

Le projet ne détient aucune donnée vous concernant : il n'a rien à communiquer, corriger ou effacer. Pour tout effacer,
utilisez Réglages › Données, ou désinstallez l'application. Pour les données reçues par un service tiers, adressez-vous à
ce service.

## Modifications

Toute évolution de ce document passe par une modification publique de ce fichier dans le dépôt. Une nouvelle fonction qui
envoie une donnée à un nouveau service doit y être inscrite avant d'être publiée.

## Relief à l’horizon

Désactivé par défaut. En l’activant sur téléphone ou Android Auto, le guidage dans la zone de France métropolitaine (rectangle incluant des zones frontalières et la Corse) demande à s3.amazonaws.com des images d’altitudes Terrain Tiles. AWS reçoit l’adresse IP, l’heure et les numéros de tuiles de zoom 9, qui révèlent une zone de plusieurs dizaines de kilomètres. Les requêtes successives peuvent renseigner sur le trajet. Aucune adresse dictée ni coordonnée GPS exacte dans ces requêtes. Le cache de relief reste en mémoire. Désactiver le réglage pour arrêter les nouveaux téléchargements.

## Immersion 4.0

Les prévisions Android Auto sont facultatives et désactivées par défaut. Elles adressent à Open-Meteo des points de l’itinéraire arrondis à deux décimales et des échéances de prévision. Leur combinaison peut révéler le trajet. L’analyse des allures habituelles utilise les trajets locaux déjà enregistrés, sans transfert supplémentaire. Les séries OBD2 restent en mémoire pendant la consultation et ne modifient pas les calculateurs.
