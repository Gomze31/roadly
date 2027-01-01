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
- Pour un nouveau calcul local, installer [BRouter](https://github.com/abrensch/brouter), télécharger les régions traversées et configurer son profil voiture rapide. En cas d’échec du calcul en ligne, utiliser **Calculer avec BRouter** pour un trajet voiture direct sans restrictions. Vérifier le tracé avant le départ. Ce calcul ne vérifie ni les fermetures ni les péages. La carte et la recherche restent distinctes.

### Pendant le trajet

- Le SUV est une représentation graphique. Les indications lumineuses suivent les manœuvres prévues, indépendamment des clignotants du véhicule.
- Essayer dans la commande vocale Roadly « Je veux arriver avant 18 h 35 », « Coût aller-retour » et « Préviens-moi dix minutes avant l’arrivée ». Le rappel concerne le guidage en cours. Voir [le protocole Android Auto](GEMINI-AUTO.md) pour distinguer la livraison des requêtes Gemini de leur interprétation.
- L’écran passager du téléphone montre la progression et permet de partager ponctuellement la position. À moins de 200 m, sur la dernière manœuvre avec une position fiable, Roadly indique le côté de la rue si le fournisseur le précise.

### Après le trajet

- Ouvrir le véhicule garé sur la carte pour ajouter une photo du niveau ou de la place. La vignette reste liée à ce stationnement.
- Dans la relecture d’un trajet voiture, la souplesse correspond au pourcentage du temps de roulage observé avec une variation de vitesse au plus égale à 1,5 m/s² en valeur absolue. Il faut une minute exploitable. Les intervalles hors de 0,75 à 6 secondes, les arrêts, les vitesses manquantes et les variations aberrantes sont ignorés. Cet indicateur ne mesure ni les émissions ni la sécurité du conducteur.
