# Design system Roadly — identité « graphite et volt »

Module : `core:designsystem`. Refonte du 2026-12-10. Objectif : une interface de cockpit GPS sobre et précise, panneaux de verre posés sur la carte, écrans pleine page en cartes opaques. Aucun composant Android « brut » dans les écrans : tout passe par ces composants.

## Direction artistique

- **Graphite et volt.** Des surfaces neutres (graphite la nuit, papier le jour) et une seule couleur vive : le volt (`#C8F031`), celui des marquages rétroréfléchissants. Tout le reste est en nuances de gris.
- **La couleur dit où regarder.** Le volt est réservé à ce qui guide (tracé, position), à ce qui est actif (sélection, interrupteur) et à l'appel à l'action de l'écran. Les icônes d'une liste ou des boutons de la carte sont neutres. L'ambre et le rouge gardent leur sens : vigilance, danger.
- **Aplats, pas d'effets.** Aucun dégradé (`brandGradient()` rend une couleur unie), aucune ombre colorée (`softShadow` est toujours neutre), un seul reflet discret sur le verre.
- **Une seule famille de caractères.** Inter partout ; la hiérarchie vient de la taille, de la graisse (demi-gras et gras) et d'un interlettrage serré sur les titres et les chiffres.
- **Des rectangles aux coins francs.** Les rayons s'emboîtent (12, 14, 16, 22, 24) ; seuls les boutons ronds de la carte restent des cercles.
- **Le jour, l'encre.** Sur fond clair le volt ne tient pas le contraste en texte ni en icône : `brand` passe à l'encre, et le volt reste l'aplat des appels à l'action (`accent`), avec un texte à l'encre. Pour colorer un texte ou une icône avec l'accent, utiliser `accentTint`, jamais `accent`.
- **La marque.** `RoadlyMark` : deux bords de chaussée qui convergent vers l'horizon, ligne médiane en volt. Même dessin que l'icône de l'application et que la petite icône des notifications.

## Tokens

`LocalRoadlyColors.current` (`RoadlyColorScheme`) :

| Jeton | Usage |
|---|---|
| `background` | fond des écrans pleine page et de la carte en attente |
| `surface`, `surfaceElevated` | cartes opaques (listes, réglages), feuilles modales |
| `glass`, `glassBorder`, `glassHighlight` | panneaux translucides posés sur la carte |
| `textPrimary`, `textSecondary`, `textTertiary` | texte principal, secondaire, légendes en capitales |
| `brand`, `brandBright`, `onBrand`, `brandSoft` | ce qui guide et ce qui est sélectionné : volt la nuit, encre le jour ; `onBrand` est l'encre sur le volt, le blanc sur l'encre |
| `accent`, `onAccent`, `accentSoft`, `accentTint` | aplat volt des appels à l'action (Démarrer, Rouler, Valider) et de l'interrupteur activé, dans les deux thèmes ; `accentTint` pour un texte ou une icône |
| `routeActive`, `routeInactive`, `routeCasing` | couleurs du tracé MapLibre (halo + trait, alternatives, liseré) |
| `buildings3d` | façades des bâtiments en 3D pendant le guidage |
| `danger`, `dangerSoft`, `warning`, `success` | arrêter / erreurs, vigilance / ralentissements, services / en ligne |
| `speedRing` | bord rouge du panneau de limitation |

Teintes du cockpit : `CockpitTint` (VOLT par défaut, AZUR, VIOLET, MAGENTA, MINT, CORAL, AMBER) → `RoadlyTheme(tint = …)` remplace `brand`, `brandBright`, `routeActive`.

Typographie (`MaterialTheme.typography`, Inter seule) : `displayMedium` (durée d'itinéraire en grand), `titleLarge/Medium/Small`, `bodyLarge/Medium/Small`, `labelLarge/Medium/Small`. Styles dédiés : `NavDigits` (vitesse/distance), `Overline` (capitales espacées), `StatValue` (valeurs tabulaires). Mode conduite : `RoadlyTheme(drivingMode = true)` → ×1,3 et cibles 56 dp (`LocalDrivingMode`).

Formes : `RoadlyShapes.Tile` 12, `Chip` 14, `Button` 16, `Card` 22, `Panel` 24, `Pill` cercle, `Sheet` 28 haut. Espacements : `RoadlySpacing.xxs/xs/s/sm/m/l/xl/xxl`, `touchTarget` 48, `touchTargetDriving` 56, `screenEdge` 12. Durées : `RoadlyMotion.fast/normal/slow`.

Composants Material bruts (`AlertDialog`, menus, sélecteurs de date et d'heure) : `RoadlyTheme` renseigne les conteneurs (`surfaceContainer*`), les contours et les formes de `MaterialTheme` d'après les tokens ci-dessus. Une fenêtre d'alerte écrite sans rien préciser sort donc en graphite, coins de 24, boutons à la couleur de marque. Un composant qui pose du texte sur l'accent (cadran de `TimePicker`) précise `onAccent` lui-même : le blanc par défaut de Material y est illisible.

Paysage : le bouton d'action principal d'un écran reste épinglé hors de la zone qui défile (« Rouler » sur l'écran d'itinéraires) ; une pile de boutons ronds qui dépasse la hauteur passe en ligne (accueil).

Effets (`theme/Effects.kt`) : `Modifier.softShadow(shape, color)` (ombre toujours neutre), `brandGradient()` (aplat de marque, conservé pour les appelants qui attendent un `Brush`), `Modifier.glassHighlight()`.

## Tailles et adaptation à l'écran

- **Maquette de référence : 400 dp de large** (téléphone Android courant). En dessous, `LocalUiScale` réduit l'interface jusqu'à 0,85 (`UiScale.forWidth`) : typographie et tailles marquées `* LocalUiScale.current` / `.scaled()`.
- **Typographie proche de l'échelle Material 3** : titre principal 28 sp, titre 19 sp, corps 15 sp ; Inter demi-gras et gras, interlettrage serré, pour titres, chiffres, boutons et capitales ; Inter normal pour le texte courant. Mode conduite : ×1,15.
- **Taille de police du téléphone respectée** (sp), jamais neutralisée : pas de hauteur fixe sur un élément qui contient du texte (`heightIn(min = …)`), texte sur une ligne avec « … ».
- **Place réduite** (`isCompactSpace()` : < 380 dp ou police > 115 %) : les libellés secondaires disparaissent (« MODIFIER », icônes au-delà de deux sur une alternative) plutôt que de couper le texte principal.
- **Cibles tactiles ≥ 48 dp** (Material / accessibilité Android), 52 dp pour les boutons ronds de la carte.
- Vérification : rendus à 372 dp (HONOR Magic 8 Pro) et à 360 dp avec police 130 % (`*Screenshots`, `-PscreenshotsDir`).

## Composants

| Composant | Rôle |
|---|---|
| `GlassPanel` | panneau translucide sur la carte (ombre douce, reflet, bord) |
| `SurfaceCard` | carte opaque pour les écrans de liste |
| `GlassButton(style = Primary / Brand / Secondary / Danger / Ghost)` | boutons ; `Primary` = aplat volt ; `Brand` = aplat de marque ; aucun dégradé |
| `GlassIconButton` | bouton carré verre (barre du haut) ; `badge` = point orange |
| `RoundIconButton(style = Brand / Danger / Glass / Accent)` | bouton rond plein (recentrer, arrêter, replier) |
| `GlassChip(selected, compact, trailing)` | puces de filtre / option |
| `ComingSoonTag`, `PremiumTag`, `Tag`, `OverlineText`, `StatusDot` | étiquettes et surtitres |
| `IconTile(style = Brand / BrandFilled / Accent / Warning / Danger / Neutral)` | tuile d'icône carrée (coins 12) ; `Brand` est neutre (icône au ton du texte), la couleur est réservée à `BrandFilled`, `Accent`, `Warning`, `Danger` ; `ColorDotIcon` pastille ronde |
| `StatTile(value, label)` | valeur + légende en capitales ; `StatRow(label, value)` |
| `SpeedBadge(speed, limit, tolerance)` + `SpeedLimitSign(limit)` | compteur et panneau de limitation |
| `NavInfoBar(eta, minutes, km, showRecenter, onRecenter, onStop)` | barre d'information du guidage |
| `HorizonStrip(items, title, density, alert)` | ruban « la route à venir », échelle log 0–5 km (`HorizonItem`, `HorizonKind`, `HorizonScale`) ; `alert` (« Vigilance active », zone de danger traversée) prend l'en-tête et passe le rail au rouge |
| `SettingsGroup(title)`, `ListRow`, `ToggleRow`, `RowDivider`, `SegmentedControl`, `roadlySwitchColors()` | écrans de réglages et listes |
| `RoadlyTopBar(title, onBack, overline, actions)`, `RoadlyScreen` | barre de titre et fond des écrans pleine page (`RoadlyScreen` règle aussi les icônes des barres du système) |
| `RoadlyMark(size, disc)` | la marque Roadly, dessinée au trait dans une pastille graphite (barre de recherche, en-tête d'itinéraire) |
| `SystemBarIcons(darkIcons)` | couleur des icônes des barres du système pour l'écran affiché ; à appeler par tout écran à carte (`!isDark`) |
| `RouteHeadline`, `RouteOptionRow`, `RouteCard` | panneau « Votre choix » et alternatives |
| `GlassBottomSheet` | feuille modale |
| `EmptyState`, `ErrorState`, `LoadingRow`, `OfflineBanner` | états |
| `ManeuverIcon`, `ManeuverType.icon()` | icônes de manœuvre |
| `GlassSearchBar` | barre de recherche |

Règles :

- Jamais de `Color(0x…)` dans un écran : tout vient de `LocalRoadlyColors`.
- Toute action affichée a un effet réel ; une fonction sans source est `enabled = false` + `ComingSoonTag()`.
- Chaque composant a deux aperçus (`@Preview` Nuit et Jour).
- Les chiffres de guidage utilisent `NavDigits` / `StatValue` (`tnum`).
- Panneaux sur la carte : marge `RoadlySpacing.screenEdge`, coins `RoadlyShapes.Panel`.
- Lisibilité en conduite : contrastes ≥ 4,5:1 texte / fond de panneau ; cibles ≥ 56 dp en mode conduite.
