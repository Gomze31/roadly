# Roadly Horizon 3.0

## Sur l’écran central

La caméra s’adapte à la géométrie des prochains virages et aux altitudes disponibles. Les bâtiments s’estompent aux bifurcations et sur les ouvrages documentés. Les voies sont présentées dans le gabarit de navigation. En présence de plusieurs flèches sur une même voie, la direction qui correspond au virage est mise en avant lorsqu’elle est identifiable. Aucune localisation à la voie près n’est déduite du GPS.

Le ciel tient compte de la lumière du jour et des observations disponibles de pluie, brouillard ou neige. Les températures proviennent d’Open-Meteo. Les données de trafic ont priorité sur la météo. Les plafonds de rendu vont de 15 à 60 images par seconde selon la température du téléphone, le mode économie, le mouvement et l’afficheur. Les performances réelles dépendent du matériel.

Dans le garage, choisissez une finition, la peinture, le toit, les jantes, les vitres, les barres et la roue de secours. La silhouette stylisée suit la pente estimée du parcours. Elle ne constitue pas un relevé de votre véhicule.

## Avant le départ

1. Dans la recherche, ouvrez les sites, villages, espaces naturels ou monuments. Sélectionnez Pause café avant de choisir la durée. L’aperçu indique les lieux trouvés. Le temps de visite et de pause est à ajouter au calcul routier. Certains sites nécessitent un accès final à pied.
2. Dans Comparer les trajets, préparez les données hors ligne. Les zones routières sont déterminées à partir des points du tracé. Ajoutez si nécessaire les zones voisines pour les détours. Le fond de carte du corridor et les adresses d’un département sont facultatifs. Conservez l’écran ouvert pendant les transferts.
3. Le calcul BRouter intégré accepte jusqu’à dix étapes. L’évitement des péages, des autoroutes et des voies non revêtues est une préférence. Les exclusions des tunnels et ferries, les horaires imposés et les poids lourds restent hors périmètre de ce moteur local.
4. Si vous utilisez un ELM327, à l’arrêt, effectuez une lecture et renseignez la capacité du réservoir. Choisissez explicitement de transmettre l’estimation au comparateur. Pendant 30 minutes, pour le même profil, un trajet sans étape dépassant 80 % de l’autonomie théorique propose une recherche de prix près d’un point en amont. Contrôlez la jauge et le détour avant de sélectionner une station. Il ne s’agit pas de télémétrie continue.
5. Le détail du trafic distingue la mesure et la tendance au passage. La tendance repose sur deux observations et ne déclenche aucun détour. Les données SIRAC de Strasbourg excluent les tronçons cyclables et les états inconnus. La couverture reste partielle et aucune heure de résorption n’est garantie.

[Essai du volant et du combiné](GEMINI-AUTO.md)

## Préparer un trajet

- Avant de partir, personnalisez le SUV dans les réglages d’apparence. Utilisez une plaque fictive. Solar et Titanium rejoignent les couleurs de tracé, avec un choix indépendant sur le téléphone et dans Android Auto. Le mode Focus du téléphone réduit les indications secondaires aux intersections.
- Les chevrons matérialisent la trajectoire sur la carte. La caméra s’élève progressivement dans les 150 derniers mètres. Les feux du SUV illustrent une décélération estimée par GPS.
- Dans la comparaison des itinéraires, consultez cinq horaires de départ. Le retard mesuré dépend des tronçons couverts. Les durées habituelles nécessitent un historique local. Les détours tiennent compte de la distance, du coût et des virages difficiles.
- Pour préparer une balade, recherchez des villages ou des sites, puis choisissez de 30 à 120 minutes. Les deux étapes sont présélectionnées à vol d’oiseau pour une voiture. Contrôlez le temps routier et les accès avant de lancer le trajet. Le retour est fixé à la position de départ.
- Téléchargez séparément les données cartographiques, le réseau routier et les adresses. L’index local utilise la [Base Adresse Nationale](https://adresse.data.gouv.fr/outils/telechargements), Licence Ouverte 2.0, par département. Renouvelez les fichiers à la demande. Les zones routières inchangées peuvent être conservées si le serveur confirme leur validité. Pour le réseau BRouter, Roadly demande le delta correspondant à la version locale, le reconstruit dans un fichier temporaire et contrôle son intégrité avant remplacement. Si ce delta manque ou échoue, le téléchargement complet reste disponible. La carte et les adresses sont des fichiers séparés, téléchargeables depuis le même panneau.
- Pour tester le recalcul local, préparez un trajet BRouter en voiture, éventuellement avec des étapes, avec toutes les zones nécessaires. Les recherches touristiques en ligne et le trafic en direct restent dépendants de la connexion.
- Pour une estimation d’autonomie, renseignez la capacité du réservoir et la consommation du véhicule. La lecture du niveau via OBD2 dépend de l’adaptateur et du véhicule. Gardez la jauge de bord comme référence.

# Guidage et trajet immersif

## Préparer son trajet

- Dans les réglages d’affichage, choisir le repère SUV ou la flèche et une palette pour le tracé du téléphone. Le réglage Android Auto est indépendant. Midnight, Arctic, Aurora et Carbon adaptent le tracé au jour et à la nuit. Le repère SUV est illustré en vue du dessus. La teinte de l’horizon varie selon l’élévation solaire.
- Pour préparer un trajet motorisé sans étape intermédiaire, demander la carte hors connexion sur la fiche du trajet et accepter séparément l’enregistrement du guidage. Un seul tracé peut être conservé. En cas d’indisponibilité réseau, sélectionner à nouveau la même destination depuis le tracé pendant les 48 heures suivantes, avec le même véhicule et les mêmes options. Conserver la destination en favori pour la retrouver sans recherche réseau. Les cartes et les indications ont des stockages distincts.
- Roadly recalcule la partie restante du tracé enregistré à 35 m maximum de celui-ci. Un trajet inédit ou un détour en dehors de ce tracé nécessite le réseau. Les fermetures peuvent avoir changé. Effacement dans Réglages → Données.

## Lire la carte

- Toucher le bandeau des événements pour ouvrir la chronologie. Le filtre « Trafic seul » regroupe incidents et ralentissements. Les événements affichés dépendent des sources disponibles et des limites de distance du guidage.
- Les voies ne sont affichées qu’avec les directions fournies. Le trait sous une voie indique sa recommandation. Les données manquantes ne sont pas remplacées par une flèche tout droit.
- La fiche trafic détaille jusqu’à cinq tronçons avec un retard estimé d’au moins 15 secondes chacun. Une tendance indicative projette la vitesse à partir de deux mesures espacées de 1 à 10 minutes, la plus récente datant de 3 minutes au plus. Horizon de projection limité à 5 minutes, variation plafonnée à 20 %. Seules les mesures contribuent au retard et au choix du détour.
- La comparaison avec les habitudes exige trois trajets similaires terminés sur le téléphone. Elle compare la durée écoulée et restante, trafic inclus, à la durée médiane des trajets complets. Après un recalcul, la comparaison repart du nouveau départ.
- La relecture des trajets enregistrés propose une vue 3D orientée selon la trace. La précision dépend des points GPS disponibles.

[Commandes vocales et essais Ford](GEMINI-AUTO.md)

## Roadly 1.0 en pratique

### Avant le départ

- Dans la fiche de trajet, appuyer sur **Comparer**. Le retard estimé porte sur les portions mesurées. Les incidents connus et les virages serrés aident à choisir. Le coût énergétique exclut les péages. Les durées habituelles reposent sur les trajets locaux comparables et exigent au moins trois observations par plage.
- La météo, si activée, situe les précipitations prévues aux points échantillonnés. Le vent traversier dépend du cap. Une prévision ne décrit pas nécessairement les conditions au passage.
- Avant une coupure, dans **Réglages → Données → Routes hors connexion**, télécharger toutes les zones traversées. Par exemple E0_N40 pour Toulouse. Les données [OpenStreetMap](https://www.openstreetmap.org/copyright) sont fournies par [BRouter](https://brouter.de/brouter/segments4/). Le moteur [BRouter](https://github.com/abrensch/brouter) et le profil car-vario sont intégrés. Enregistrer la destination dans les favoris et télécharger également la carte du trajet si nécessaire.
- Dans **Comparer** ou après échec, utiliser **Calculer hors connexion**. En voiture, choisir **Hors ligne** après un échec. Trajet automobile direct sans évitements, étapes, profil lourd ni horaire imposé. Vérifier la proposition, surtout aux abords des zones piétonnes. Les fermetures, les péages, le recalcul automatique hors ligne et la recherche d’adresses hors connexion ne sont pas garantis. Le téléphone peut aussi utiliser BRouter externe en secours.

### Pendant le trajet

- Le SUV est une représentation graphique. Les indications lumineuses suivent les manœuvres prévues, indépendamment des clignotants du véhicule.
- Essayer dans la commande vocale Roadly « Je veux arriver avant 18 h 35 », « Coût aller-retour » et « Préviens-moi dix minutes avant l’arrivée ». Le rappel concerne le guidage en cours. Voir [le protocole Android Auto](GEMINI-AUTO.md) pour distinguer la livraison des requêtes Gemini de leur interprétation.
- L’écran passager du téléphone montre la progression et permet de partager ponctuellement la position. À moins de 200 m, sur la dernière manœuvre avec une position fiable, Roadly indique le côté de la rue si le fournisseur le précise.

### Après le trajet

- Ouvrir le véhicule garé sur la carte pour ajouter une photo du niveau ou de la place. La vignette reste liée à ce stationnement.
- Dans la relecture d’un trajet voiture, la souplesse correspond au pourcentage du temps de roulage observé avec une variation de vitesse au plus égale à 1,5 m/s² en valeur absolue. Il faut une minute exploitable. Les intervalles hors de 0,75 à 6 secondes, les arrêts, les vitesses manquantes et les variations aberrantes sont ignorés. Cet indicateur ne mesure ni les émissions ni la sécurité du conducteur.

### Suivi familial facultatif

Les deux téléphones doivent utiliser le même [serveur communautaire](BACKEND.md) avec le module de suivi. À l’arrêt, ouvrir la fiche du trajet pendant le guidage puis la vue passager. Choisir **Partager pendant 30 min** et envoyer le code à un proche. Sur le second téléphone, aller dans **Réglages → Communauté → Suivre un proche**. Le code donne accès à la dernière position approximative et à l’heure d’arrivée estimée. Ne pas le publier. Le suivi peut être arrêté dans la fiche du trajet. L’affichage peut être interrompu si le téléphone met Roadly en veille.

### Compléments du guidage

- Dans la comparaison, le profil altimétrique apparaît lorsque Valhalla fournit des altitudes. Il présente le relief du parcours et ses extrêmes. Le fond de carte reste indépendant.
- Les données de circulation de Nantes Métropole complètent les flux de Rennes et Bordeaux. Les relevés urbains de plus de quinze minutes sont écartés. Un tronçon sans mesure ne permet pas de déduire une circulation fluide.
- La lecture ponctuelle OBD2 reconnaît aussi les réponses moteur simples avec en-tête CAN 7E8 ou 18DAF110. Les réponses contradictoires sont ignorées.
- La silhouette du SUV reprend les proportions générales de l’EcoSport européen. Le modèle est stylisé. Voir les [dimensions de référence](https://s3-eu-west-1.amazonaws.com/assetseu.izmocars.com/toolkitPDFs/2018/Ford/Ecosport/2018-Ford-Ecosport-SUV-1036.pdf#page=18).

## Horizon 3.0.2

Dans les réglages d’affichage, sous Repère de navigation, activer **Relief à l’horizon**. En guidage incliné sur téléphone et Android Auto, deux silhouettes translucides suivent le cap de la caméra. Le profil est échantillonné autour du véhicule environ tous les 480 m. Les hauteurs ne déforment pas les routes. En plaine, en tunnel, sans données ou à faible inclinaison, le relief peut être invisible. Le relief est indicatif, sans rôle dans les instructions de conduite.

## Immersion 4.0

- Sur le téléphone et dans Android Auto, sélectionner la palette souhaitée. Crystal Day rejoint Midnight et Aurora. Les volumes prennent une teinte selon la hauteur. Sur Android Auto, les ombres des bâtiments et ponts sont stylisées.
- Relief à l’horizon calcule un maillage à partir de douze anneaux d’altitudes. Le fond routier reste projeté par MapLibre. Le ruban suit les coordonnées de la route, avec une ombre sur pont et en pente. Le SUV reste un modèle stylisé.
- Les voies sont indicatives. De deux à six voies documentées, le turquoise matérialise les recommandations sur l’approche. La bande de trafic sur Android Auto s’étend de la position actuelle à l’arrivée. Gris signifie sans mesure. Les ralentissements habituels sont des observations locales, jamais une fermeture confirmée.
- Dans les réglages Android Auto, les prévisions facultatives signalent les conditions prévues aux points échantillonnés. Un soleil bas est estimé à partir du cap et de l’heure de passage. La caméra s’élargit près des bouchons mesurés. Les effets les plus coûteux sont réduits en économie d’énergie ou en cas de chauffe.
- À l’arrêt, l’option OBD2 permet dix relevés au maximum par connexion. Le suivi s’arrête si la vitesse est inconnue ou non nulle, si le panneau passe en arrière-plan ou à votre demande. Débit, vitesse et codes dépendent du véhicule et de l’adaptateur.

## Chaussée en relief dans la version 4.0.2

Pendant le guidage en perspective, la chaussée devant le véhicule est maillée en trois dimensions sur téléphone et Android Auto. Les hauteurs fournies par Valhalla sont demandées tous les 30 m en voiture, puis interpolées le long du trajet. Les sections relient les bords, le centre et les flancs du tablier. Les chevrons suivent cette surface.

Le relief relatif est limité à 7 m et se raccorde progressivement au fond de carte. Les largeurs et épaisseurs sont illustratives. Les routes voisines restent sur le fond MapLibre. Une vue verticale, un tunnel ou des altitudes insuffisantes conservent le tracé au sol. Recalculez un ancien itinéraire pour obtenir le nouvel échantillonnage.

## Routes proches sur Android Auto en 4.0.4

Activer **Bâtiments et routes 3D** puis utiliser la perspective en conduite libre ou en guidage. Sur la carte vectorielle, les routes proches sont extrudées par MapLibre à partir des tuiles déjà chargées. Ce calque indépendant de l’itinéraire conserve au maximum 640 segments parmi les plus proches à moins de 420 m du centre de la caméra. Le zoom doit atteindre 15 et la caméra au moins 23° d’inclinaison. Le mode aérien, l’économie d’énergie et une température élevée désactivent ce calque.

Le niveau relatif des ponts est illustratif. Les largeurs sont estimées en l’absence de données. Les tunnels, passages souterrains, pistes piétonnes et tuiles manquantes restent sur le fond standard. Ces volumes ne remplacent ni un modèle numérique de terrain ni les informations de guidage. Le rendu de la chaussée guidée continue à utiliser les altitudes disponibles.

Le test Android CarStreetSurfaceTest utilise une surface virtuelle de 960 × 540 et un point public fixe à Toulouse, sans destination. Il nécessite le paramètre d’instrumentation roadlyTiles=true et un accès aux tuiles. Il produit les captures street-before.png et street-test.png dans les fichiers privés de l’application d’essai.
