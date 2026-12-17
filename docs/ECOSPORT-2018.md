# Roadly sur Ford EcoSport 2018

Étude du 17 décembre 2026 • Base [v0.1.295](https://github.com/Gomze31/roadly/releases/tag/v0.1.295) • Branche locale `codex/guidage-ecosport`

![Proposition de guidage](images/roadly-ecosport.svg)

La maquette montre un trajet fictif. Seuls le compteur et la transmission au véhicule sont développés ici. Android Auto compose les cartes de guidage et Ford contrôle le rendu au combiné. Les formes, les couleurs et la position des indications peuvent donc varier.

## Comparaison avec Sillaxe

Les [captures du site](https://sillaxe.app/) montrent une carte dégagée, la prochaine instruction en haut, la vitesse près de la limitation et le temps restant en bas. La [fiche Android](https://play.google.com/store/apps/details?id=app.sillaxe) précise que le rappel au combiné dépend du véhicule. Les observations portent sur les captures publiques et le code de Roadly.

| Usage | État de Roadly et recommandation |
|---|---|
| Choix du trajet | Garder les variantes visibles. Mettre en avant le temps gagné, la différence de coût et les péages. La [proposition 33](https://github.com/Gomze31/roadly/pull/33) intégrée localement permet de préférer le plus court. |
| Guidage | Conserver le ruban Horizon du téléphone. En voiture, le nouveau bloc graphite place vitesse et limitation côte à côte. La limitation suivante disparaît si elle manque de place. |
| Communauté | La proposition 33 ajoute le vote, la confirmation en route et le verrouillage anti-pluie. Essai du vote à prévoir avec le service communautaire configuré. |
| Longs trajets | Le projet inclut prix des stations, météo du trajet, aires, parkings et replay. Priorité proposée après le test Ford, choisir l’heure de pause puis classer les aires par détour réel et disponibilité des services. |
| Autres écarts | Aucun intercom ni convoi identifié dans les modules examinés. Une telle fonction nécessiterait un service de communication et des choix de confidentialité. |

## Deux affichages, une session

Le [journal des essais antérieurs](ANDROID-AUTO.md) identifie SYNC 3 sur cet EcoSport. Le fonctionnement de Sillaxe signalé sur cette voiture est encourageant. La [documentation Android](https://developer.android.com/reference/androidx/car/app/navigation/NavigationManager#updateTrip(androidx.car.app.navigation.model.Trip)) indique que l’hôte peut exploiter le trajet pour le combiné ou l’affichage tête haute.

L’envoi de la prochaine manœuvre suit désormais la session, y compris après un retour à l’accueil Roadly. La voie en cours provient de la manœuvre précédente si elle est renseignée. La prochaine rue, les voies conseillées, la distance et l’arrivée estimée sont transmises séparément. Pendant le recalcul ou la perte GPS, Roadly retire la flèche et transmet un état d’attente. La fin de navigation réinitialise le diagnostic. Aucune carte secondaire ni modification du véhicule n’est nécessaire pour demander ce rappel de direction.

## Vérification dans la voiture

1. À l’arrêt, relever la version SYNC et celle d’Android Auto. Conserver le même téléphone, le même câble, le même écran du combiné et la même destination pour les deux applications. Terminer le guidage Sillaxe avant d’ouvrir Roadly.
2. Pour l’essai sur véhicule, utiliser une [distribution de test Google Play](https://developer.android.com/training/cars/testing#test-real-vehicles). L’APK local `fr.roadly.debug` peut cohabiter avec Roadly. Une installation directe peut être absente du lanceur Android Auto. L’option sources inconnues ne couvre pas la Car App Library.
3. Vérifier la présence de Roadly sur l’écran central. Lancer un itinéraire. Dans Réglages › Android Auto, vérifier les deux lignes du diagnostic à l’arrêt. Le statut envoyé confirme uniquement l’appel à Android Auto.
4. Confier les observations en mouvement à un passager. Comparer le sens du virage et la décroissance de la distance, puis une sortie de rond-point. Vérifier que le rappel continue après retour à l’accueil Roadly et disparaît à l’arrêt du guidage.
5. En cas d’écart, noter la première étape en défaut. Si l’écran central fonctionne et que l’envoi est indiqué, comparer le même virage avec Sillaxe et relever la version de SYNC avant toute conclusion sur le matériel.

## Validation locale

La suite Android a produit 1 715 réussites, 9 tests ignorés et aucun échec. Cinq rendus supplémentaires du compteur ont été générés sous Robolectric en 800 × 480. Le fond uni isole le calque de Roadly. L’APK de débogage est signé et vérifié. Le rendu derrière le volant, les services distants et l’installation via Google Play restent à valider.
