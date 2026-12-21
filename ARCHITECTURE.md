# ARCHITECTURE.md — Roadly

Pour la branche Next, consulter [le dossier de validation](docs/NEXT.md).

Historique au 2026-10-30 (Phase 2 : guidage). Les décisions d'exécution sont dans `docs/superpowers/DECISIONS-v1.md`, la spec dans `docs/superpowers/specs/2026-10-30-roadly-v1-design.md`.

## 1. Principes

- Android natif : Kotlin 2.2, Jetpack Compose + Material 3 (thème « verre » Roadly), MVVM, Coroutines/Flow, Hilt, Room, DataStore, OkHttp + kotlinx.serialization, MapLibre.
- Fournisseurs derrière des interfaces Kotlin dans `core:*` ; implémentation liée par Hilt ; URL de base modifiables à l'exécution (DataStore). Aucune clé API dans le code.
- Aucune donnée inventée : ce qui n'a pas de source s'affiche « — » ou « Bientôt ».
- Les `feature:*` ne dépendent que de `core:*`. `core:model` et `core:common` sont des modules JVM purs.

## 2. Modules (21 : `app`, 12 `core:*` dont `core:assistant` et `core:radar`, 8 `feature:*` dont `feature:assistant` et `feature:car`)

`core:radar` (JVM pur) : modèle radar, parseurs des jeux officiels, fusion, moteur géospatial et machine à états des alertes — voir `docs/RADAR-INTELLIGENCE.md`.

```
app                 Application Hilt, MainActivity, NavHost typé, résolution du thème, permission localisation
core:model          GeoPoint, Place, Route/Maneuver, VehicleProfile, LocationFix (JVM pur)
core:common         Outcome/AppError, Formatters, SunTimes, DispatcherProvider (JVM pur)
core:designsystem   tokens (violet marque / orange action, CockpitTint), RoadlyTheme, Glass*/SurfaceCard, boutons, tuiles, SpeedBadge,
                    NavInfoBar, HorizonStrip, ListRow/ToggleRow/SegmentedControl, RoadlyTopBar, RouteHeadline/RouteOptionRow (docs/DESIGN-SYSTEM.md)
core:data           ApiClient (OkHttp, UA, cache, retry 429), ProviderConfig(+Repository), Room, DataStore, ConnectivityObserver
core:location       LocationRepository (Fused), LocationMode (+ GUIDANCE 1 Hz prioritaire), LocationPermissionState, PermissionEvents, FakeLocationRepository
core:map            MapController + RoadlyMap (MapLibre), couches GeoJSON (position, tracés, marqueurs), caméra différée
core:geocoding      GeocodingProvider : BAN, Photon, CoordinateParser, CompositeGeocoder ; NearbyPoiProvider (Photon reverse + osm_tag, PoiCategory)
core:routing        RoutingProvider : Valhalla ; Polyline6 ; RouteAlternativesUseCase ; FuelCostCalculator
core:navigation     RouteTracker, AnnouncementPolicy, SpeedSmoother, NavigationSession (StateFlow<NavigationState>), SpeechService (TTS fr-FR),
                    SpeedLimitProvider (Valhalla trace_attributes, auto-hébergé), NavigationService (premier plan location + notification)
feature:home        carte, position, badge vitesse, recentrage, panneau inférieur, permission, appui long
feature:search      recherche, récents, favoris, fiche lieu
feature:route       comparaison 3 itinéraires, heure de départ, coût, préférences d'itinéraire, « Démarrer »
feature:settings    véhicule, thème, voix et sons, alertes de vitesse, préférences d'itinéraire, données, fournisseurs, à propos
feature:navigation  écran de guidage en mode conduite : bandeau, voies, Horizon, ETA, vitesse/limitation, arrivée
feature:trips       historique des trajets (bilan, liste) et Replay (timeline, vitesse de lecture)
feature:car         Android Auto (Car App 1.7, navigation) : accueil, recherche, itinéraires, guidage, conduite libre ; carte MapLibre
                    rendue sur la surface de l'hôte (core:map SurfaceMapHost) — voir docs/ANDROID-AUTO.md
core:scooter        mode trottinette (JVM pur) : profil de routage, réglementation par pays, classification des voies,
                    confort / sécurité, autonomie, phrases, coordinateur de guidage, intentions Roadly AI (docs/SCOOTER.md)
```

## 3. Flux principaux

- **Position** : `FusedLocationRepository.fixes` (shareIn, WhileSubscribed 5 s) → `HomeViewModel` (reverse BAN si > 50 m) → `MapController.setUserLocation` / `applyCameraMode`.
- **Recherche** : `SearchViewModel` debounce 300 ms → `CompositeGeocoder` (coordonnées locales, sinon BAN ‖ Photon en parallèle, fusion/dédoublonnage) → fiche lieu → `RouteRoute(destLat, destLon, destName)`.
- **Itinéraires** : `RouteAlternativesUseCase` lance 3 `RoutingProvider.route` en parallèle (FASTEST / SHORTEST / NO_TOLL), tolère les échecs partiels, calcule arrivée et coût carburant → `MapController.setRoutes/fitBounds`.
- **Thème** : `ThemeMode` (DataStore) + tick 60 s + `SunTimes` (dernière position) → `ThemeResolver.isDark` → `RoadlyTheme` + style de carte clair/sombre.
- **Permission** : `MainActivity` (launcher) → `LocationRepository.refreshPermission / markDeniedForever` (DENIED_FOREVER persisté) → `PermissionEvents.changed` → `HomeViewModel`.
- **Guidage** : « Démarrer » → (API 33+ POST_NOTIFICATIONS) → `NavigationSession.start` → `LocationRepository.setGuidanceActive(true)` (1 Hz) + `NavigationService` (premier plan `location`) → pour chaque fix : `SpeedSmoother` → `RouteTracker.update` → `AnnouncementPolicy` → `SpeechService` ; hors itinéraire → `RoutingProvider.route` (≤ 1/10 s) ; > 3 s sans fix → extrapolation ; `StateFlow<NavigationState>` → `NavigationViewModel` / notification. Arrivée ou « Arrêter » → GPS relâché, service arrêté.

## 3 ter. Roadly 1.0 (2026-11-05, `docs/ROADLY-1.0.md`)

- **Profil de route** : `NavigationSession` → `RouteAttributesProvider` (`ValhallaRouteAttributesProvider`, une requête `trace_attributes` `edge_walk` par tracé, cache des 6 derniers) → `RouteAttributes` (tronçons de limitation, portiques `toll_gantry`, en abscisses du tracé). À chaque position : limitation courante, prochaine limitation, portiques franchis. Repli sur `SpeedLimitProvider` (fix par fix, auto-hébergé) quand le profil ne sait pas.
- **Mémoire de conduite** : `DriveMemoryRepository` (`core:data`, DataStore JSON) — rappels de péage en flux libre (écrits à l'arrivée ou à l'arrêt) et véhicule garé (écrit à l'arrivée voiture / moto) ; lus par l'accueil.
- **Conduite libre** : `FreeDriveSession` (`core:navigation`, exclusive du guidage) → `RoadSnapshotProvider` (`map_snap` espacé selon `RoadQueryPolicy`), zones `VigilanceRepository` autour de la position, `TripRecorder` ; `NavigationService` reste au premier plan tant que le guidage **ou** la conduite libre est actif. Écran `FreeDriveScreen` (`feature:navigation`), bouton compteur de l'accueil.

## 3 bis. Mode trottinette (LOT 13)

- **Itinéraires** : `RouteViewModel` → `ScooterRouteOptionsUseCase` (3 variantes Valhalla `bicycle` + `elevation_interval`) → `ValhallaScooterRouteAnalyzer` (`/trace_attributes` edge_walk + Overpass) → `ScooterRouteAnalysisBuilder` (classification, réglementation, confort) → contournement éventuel des portions interdites (`exclude_polygons`) → `ScooterRangeEstimator` → badges.
- **Guidage** : `NavigationSession.start(..., ScooterGuidanceConfig)` → `ScooterNavigationCoordinator` à chaque progression (phrases, transitions, alertes, autonomie) → `NavigationState.Guiding.scooter` ; recalcul en costing vélo puis nouvelle analyse.
- **Isolation** : préférences trottinette dans `MobilityPreferencesRepository` ; `ScooterServices?` injecté (nul = parcours voiture / moto d'origine). Détail : `docs/SCOOTER.md`.

## 4. Données locales

Room `roadly.db` (v6) : `favorite_places` (dont domicile/travail), `recent_searches` (50), `vehicle_profile` (1 ligne), `saved_routes` (Phase 4), `vigilance_zones`, `trips` (+ mode, dénivelé, énergie, batterie), `scooter_profiles`. DataStore : thème, URLs fournisseurs, drapeaux permission, réglages de guidage (voix, volume, son et tolérance de dépassement, préférences d'itinéraire). `allowBackup=false`.

## 5. Erreurs

Chaque fournisseur renvoie `Outcome.Failure(AppError)` ; aucune exception ne traverse (`safely`, `toHttpUrlOrNull`, lecture de config gardée). `ApiClient` : 429 → 2 essais (2 s, 8 s) puis `RateLimited` ; 5xx → `ProviderUnavailable` ; `UnknownServiceException` (clair HTTP refusé) → `ProviderUnavailable` ; timeout → `Timeout` ; `IOException` → `Network`.

## 6. Guidage (Phase 2) — implémenté

- `core:navigation` :
  - `RouteTracker` (pur Kotlin) : projection équirectangulaire locale sur le segment le plus proche dans une fenêtre −50/+500 m autour de la dernière position projetée, repli global (un saut global > 100 m doit être confirmé par un second fix). Garde de cap : au-delà de 2,5 m/s, les segments à plus de 90° du cap GPS sont écartés (demi-tours, ronds-points) ; à égalité de distance (10 m) on préfère la continuité le long du tracé. Restant = durées Valhalla avec la manœuvre courante au prorata. Hors itinéraire : 40 m pendant 5 fixes, ou 100 m une fois (ignoré si précision > 50 m). Arrivée : < 25 m sur la dernière manœuvre. Extrapolation plafonnée à 150 m et 10 s après le dernier fix réel.
  - `AnnouncementPolicy` : trois paliers (loin, proche, maintenant) selon la vitesse lissée (`SpeedSmoother`) : autoroute 2000/300/40 m, route 600/150/40 m, ville 300/80/40 m ; anti-répétition par (manœuvre, palier) ; pas d'annonce « maintenant » sur une position extrapolée.
  - `NavigationSession` (`@Singleton`, dispatcher confiné, verrou de génération pour qu'un `stop()` ou un nouveau `start()` invalide les tâches en vol) : recalcul au plus 1 fois / 10 s avec délai de 10 s (échec ou délai dépassé : l'ancien tracé est conservé), filtre des fixes périmés (antérieurs au démarrage, tolérance 2 s), extrapolation après 3 s sans fix, badge « GPS perdu » après 10 s, bip de dépassement (coupé si voix désactivée), filet `catch` global.
  - `SpeechService` (`AndroidSpeechService`) : TTS `Locale.FRANCE`, focus `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, volume par annonce, moteur libéré 20 s après l'arrivée.
  - `NavigationService` : premier plan de type `location`, notification avec « Arrêter », arrêt hors guidage.
  - `SpeedLimitProvider` : `ValhallaTraceSpeedLimitProvider` n'interroge jamais `openstreetmap.de` (FOSSGIS) et au plus toutes les 5 s ; `null` (« — ») sinon.
- `core:location` : `LocationMode.GUIDANCE` (1 Hz) imposé par `setGuidanceActive(true)`, prioritaire sur le mode des écrans.
- `feature:navigation` : écran de guidage, `RoadlyTheme(drivingMode = true)`, `FLAG_KEEP_SCREEN_ON`, tracé parcouru atténué (`MapController.setTraversed`, seconde source GeoJSON).
- Doubles de test partagés : `FakeUserPreferencesRepository` (`core:data`), `FakeSpeechService`, `FakeNavigationServiceController`, `TestRoutes` (`core:navigation`).
- Vérifié sur appareil à l'arrêt (HONOR Magic 8 Pro, Android 17) : service de premier plan `location`, notification et action « Arrêter », focus audio et voix Google TTS, écran maintenu allumé, refus de `POST_NOTIFICATIONS` toléré. Non vérifié en conduite : recalcul, paliers, arrivée (voir `README.md`).

## 7. Backend (Phase 3+)

Supabase : Auth (pseudonyme d'appareil puis e-mail sans mot de passe), tables `reports`, `report_votes`, `favorites`, `trips`, `shares` ; RLS par utilisateur ; Edge Functions pour l'expiration et la modération ; séparation stricte des données personnelles et communautaires. Aucune position conservée côté serveur hors signalements.

## 8. Qualité

291 tests unitaires (JVM) + 3 tests instrumentés (Room ×2, Compose ×1) verts sur appareil ; fixtures = enregistrements réels des API ; revue par diff à chaque tâche ; `FEATURES.md` tient le statut de chaque fonction.
