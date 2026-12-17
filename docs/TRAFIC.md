# Trafic sur le trajet

## Utilisation

Pendant un guidage automobile, toucher **Trafic** au-dessus de l’heure d’arrivée. La barre représente les 30 prochains kilomètres, ou la distance restante si elle est plus courte. Le premier point est la position actuelle. Le détail donne la source, la date relative, les mesures et les incidents dans l’ordre du trajet. Un incident ou ralentissement dans les 5 prochains kilomètres passe avant une portion fluide sur le bandeau.

| Couleur | Lecture |
|---|---|
| Vert | Circulation fluide mesurée |
| Orange | Trafic dense |
| Rouge | Bouchon |
| Bordeaux | Circulation impossible selon le fournisseur |
| Gris sur la barre, couleur normale sur la carte | Mesure absente, expirée ou tronçon non identifié |

Les zones de vigilance conservent la priorité sur la carte et sur l’écran Android Auto. Le rappel derrière le volant reste réservé aux directions. Pour choisir une autre route à l’arrêt, ouvrir **Trafic → Comparer les itinéraires**. Comparer les kilomètres perturbés et les kilomètres effectivement mesurés. Une option sans mesure peut être encombrée. Le guidage ajoute le retard estimé à l’heure d’arrivée. La comparaison des variantes conserve la durée de base et ajoute, si possible, la durée corrigée.

## Couverture et fiabilité

- [Circulation sur le réseau national non concédé](https://transport.data.gouv.fr/datasets/etat-de-circulation-en-temps-reel-sur-le-reseau-national-routier-non-concede). Le téléphone cherche un nouveau bulletin Traficolor toutes les deux minutes dans les secteurs traversés. Il ne transmet pas les coordonnées au service de trafic. Le nom du flux régional demandé et l’adresse IP restent visibles du serveur.
- [Incidents des DIR](https://transport.data.gouv.fr/resources/79173?locale=fr). Consultation toutes les cinq minutes pendant le guidage. Le recalcul change immédiatement le tracé de référence. Les événements ponctuels sans sens connu sont rapprochés géographiquement et peuvent concerner une route voisine. L’absence de signalement ne prouve pas la fluidité.
- Le guidage et la comparaison retirent les bulletins de plus de quinze minutes et ceux datés de plus d’une minute dans le futur. Le seuil repose sur l’heure de publication ou de mesure, indépendamment de l’heure de téléchargement. Les autres écrans historiques de Roadly ont leur propre logique.
- Les stations retenues couvrent certaines portions autour de Toulouse, Bordeaux, Marseille, Lyon, Grenoble, Saint-Étienne, du Centre-Ouest et du Massif central. Le référentiel du 17 décembre 2026 contient 410 tronçons utilisables après filtrage. Chaque extrémité doit se trouver à moins de 45 m du parcours. L’ordre des extrémités, le sens cardinal et la distance sont vérifiés. Les échangeurs, les routes parallèles et les itinéraires qui rebroussent chemin restent à contrôler sur le terrain.
- Pour régénérer l’index, récupérer [refDir.csv](https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/refDir.csv) et exécuter `python tools/traffic_stations.py build/refDir.csv` avec pyproj. Vérifier la structure du fichier et les correspondances entre identifiants et flux avant mise à jour.

## Retard et détours

Roadly distingue trois informations.

- **Retard à venir.** La durée de référence vient des manœuvres Valhalla sur la partie de route encore à parcourir. Pour chaque portion mesurée, Roadly calcule le temps de traversée à la vitesse moyenne publiée et ajoute seulement le dépassement positif. Les sections qui se chevauchent comptent une seule fois. L’estimation peut évoluer et ne prédit pas la résorption d’un bouchon. Une vitesse nulle ou absente ne permet pas de déduire une durée. Le flux QTV exige au moins trois observations, et Rennes un indice de fiabilité d’au moins 60. Les mesures de plus de quinze minutes sont retirées.
- **Écart constaté.** Temps écoulé depuis le dernier calcul, plus durée de base restante, moins durée initiale. Disponible sur toutes les routes suivies par GPS, pauses comprises. Cet écart n’est pas ajouté une deuxième fois à l’heure d’arrivée.
- **Durée habituelle.** Comparaison locale sur 90 jours avec au moins trois trajets automobiles terminés. Même type de jour, départ à moins de 90 minutes de l’heure habituelle, extrémités distantes de moins de 300 m et distance comparable à 15 % près. La médiane ne modifie pas le guidage.

Quand le retard estimé atteint trois minutes et qu’un ralentissement se trouve entre 500 m et 30 km, Roadly peut demander un itinéraire excluant une petite zone au milieu du tronçon. Les demandes sont espacées de cinq minutes. Roadly écarte les options qui ne gagnent pas au moins trois minutes et 5 %, ignorent l’exclusion, ajoutent un péage à un parcours sans péage, perdent les étapes ou ont moins de la moitié de la distance mesurée du parcours courant. Une nouvelle route peut malgré tout comporter des portions inconnues.

Par défaut, accepter ou refuser dans la carte de trafic. La proposition expire au bout d’une minute. Après acceptation le calcul est refait, le parcours initial reste en place si les critères ne sont plus remplis. Pour autoriser la bascule sans confirmation pendant ce guidage, ouvrir **Trafic → Détours automatiques pour ce trajet**. Le choix repart désactivé lors d’un nouveau départ. Les commandes vocales « Combien de retard ? », « Accepte le détour » et « Garde mon trajet » utilisent le micro existant.

## Sources et contrôles du 17 décembre 2026

- [QTV national](https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/qtvDir.xml). Le relevé analysé comporte 1 160 vitesses admissibles avant filtrage par âge, dont 374 correspondent à l’index de 410 tronçons. Les autres stations n’ont pas toutes les coordonnées et le sens nécessaires.
- [Rennes Métropole / Autoroutes Trafic](https://data.rennesmetropole.fr/explore/dataset/etat-du-trafic-en-temps-reel/) et [Bordeaux Métropole](https://datahub.bordeaux-metropole.fr/explore/dataset/ci_trafi_l/). Les exports testés ont fourni 1 362 et 552 états interprétables avant filtrage par âge et par parcours. Bordeaux donne une couleur, sans durée chiffrée déduite de celle-ci. Les tronçons urbains exigent deux extrémités à 22 m maximum du tracé dans le bon ordre. Les données urbaines peuvent recouper les stations nationales.
- Les huit flux régionaux et le fichier national d’incidents ont été lus séparément. Ces essais ne mesurent pas la couverture de toutes les rues, des autoroutes concédées ni de l’outre-mer. Sur le téléphone, les fournisseurs peuvent être indisponibles. L’index national et les données urbaines ne sont pas une garantie de trafic partout.

## Hors connexion et convoi

Le bouton de téléchargement de la carte reste disponible avant le départ. En cas de redémarrage après interruption, Roadly peut reprendre le dernier tracé local quand le routeur est indisponible, si le profil et les préférences sont identiques, dans les six heures et à 35 m maximum du tracé. Le premier segment est raccourci et l’ancienne consigne de départ remplacée. Les étapes sont dans la géométrie mais ne sont pas restaurées comme liste éditable. Le calcul d’un itinéraire inédit et les détours nécessitent le réseau. En tunnel, le suivi extrapolé reste volontairement borné par le moteur de guidage.

Le panneau **Trafic → Convoi** utilise le serveur communautaire auto-hébergeable déjà pris en charge par Roadly. Sur un serveur de test, appliquer `backend/supabase/schema.sql`, puis `backend/supabase/convoy.sql`. Les participants utilisent le même serveur. Créer un groupe à l’arrêt, copier le code privé et le partager avec les personnes choisies. Les messages prédéfinis sont relevés toutes les quinze secondes tant que le groupe reste ouvert en guidage. Aucun envoi de coordonnées. Aucun interphone audio. Les codes donnent accès au groupe, sans vérification de l’identité des participants. Le test SQL local a utilisé PostgreSQL embarqué avec une fonction de quota simulée, sans téléphone ni serveur public.
