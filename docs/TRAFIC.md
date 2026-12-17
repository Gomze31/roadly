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

Les zones de vigilance conservent la priorité sur la carte et sur l’écran Android Auto. Le rappel derrière le volant reste réservé aux directions. Pour choisir une autre route à l’arrêt, ouvrir **Trafic → Comparer les itinéraires**. Comparer les kilomètres perturbés et les kilomètres effectivement mesurés. Une option sans mesure peut être encombrée. Les durées et l’heure d’arrivée ne sont pas corrigées selon les bouchons.

## Couverture et fiabilité

- [Circulation sur le réseau national non concédé](https://transport.data.gouv.fr/datasets/etat-de-circulation-en-temps-reel-sur-le-reseau-national-routier-non-concede). Le téléphone cherche un nouveau bulletin Traficolor toutes les deux minutes dans les secteurs traversés. Il ne transmet pas les coordonnées au service de trafic. Le nom du flux régional demandé et l’adresse IP restent visibles du serveur.
- [Incidents des DIR](https://transport.data.gouv.fr/resources/79173?locale=fr). Consultation toutes les cinq minutes pendant le guidage. Le recalcul change immédiatement le tracé de référence. Les événements ponctuels sans sens connu sont rapprochés géographiquement et peuvent concerner une route voisine. L’absence de signalement ne prouve pas la fluidité.
- Le guidage et la comparaison retirent les bulletins de plus de quinze minutes et ceux datés de plus d’une minute dans le futur. Le seuil repose sur l’heure de publication ou de mesure, indépendamment de l’heure de téléchargement. Les autres écrans historiques de Roadly ont leur propre logique.
- Les stations retenues couvrent certaines portions autour de Toulouse, Bordeaux, Marseille, Lyon, Grenoble, du Centre-Ouest et du Massif central. Le référentiel du 17 décembre 2026 contient 350 tronçons utilisables après filtrage. Chaque extrémité doit se trouver à moins de 45 m du parcours. L’ordre des extrémités, le sens cardinal et la distance sont vérifiés. Les échangeurs, les routes parallèles et les itinéraires qui rebroussent chemin restent à contrôler sur le terrain.
- Pour régénérer l’index, récupérer [refDir.csv](https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/refDir.csv) et exécuter `python tools/traffic_stations.py build/refDir.csv` avec pyproj. Vérifier la structure du fichier et les correspondances entre identifiants et flux avant mise à jour.

## Vérifications du 17 décembre 2026

Les sept fichiers DATEX II testés ont fourni 339 identifiants de stations exploitables dans l’index. Ce chiffre décrit les échantillons, sans garantie de disponibilité continue. Le fichier national contenait 265 événements lus par le parseur, mais sa publication était trop ancienne pour le guidage. Les essais automatisés incluent l’A620 dans les deux sens, le changement de trajet, la perte GPS, le périmètre des couleurs, les données périmées, les incidents dépassés et le chevauchement de tronçons. Les rendus isolés sous Robolectric utilisent des données fictives. Essai sur téléphone avec MapLibre et sur SYNC 3 encore nécessaire.

## Priorités de conception proposées

1. **Rendre les détours comparables.** Afficher en une ligne le temps, le coût des péages et la distance réellement couverte par les mesures. Ajouter une estimation de retard uniquement après comparaison avec des temps réels sur des trajets répétés. Demander une confirmation avant un changement de trajet.
2. **Alléger l’approche d’une sortie.** À l’approche d’un échangeur, donner la priorité au panneau, à la voie conseillée et à la distance. Replier la barre de trafic si elle masque la carte. Tester en paysage, de nuit et en grandes polices.
3. **Mieux couvrir les trajets quotidiens.** Évaluer les flux des métropoles et des concessionnaires, puis mesurer la part réellement couverte par sens de circulation. Ne pas extrapoler une vitesse à toute une rue.
4. **Préserver le guidage sans réseau.** Précharger le corridor de carte et les manœuvres, indiquer l’âge des données et mesurer la reprise après un tunnel. Vérifier les droits de mise en cache des cartes avant déploiement.
5. **Comparer Roadly et Sillaxe sur le même trajet.** Relever l’écart d’heure d’arrivée, les mauvaises alertes de sens inverse, la continuité du combiné et les retards de recalcul sur trois parcours différents. Utiliser un passager pour consigner les observations.
