# Roadly Ultimate - A5 competition study

Date: 2026-11-23. Author: research agent A5. Scope: Google Maps, Waze, TomTom (app and GO), Sygic, HERE WeGo, Apple Maps (concepts), Garmin, Organic Maps, OsmAnd, Magic Earth, Coyote, compared with Roadly as described in `FEATURES.md`, `docs/COMPARATIF.md`, `docs/BENCHMARK-GPS.md` and the source tree.

## 0. How to read this document

Every competitor claim carries one of two labels:

- **VERIFIED [Wn]**: the page was fetched and read today (2026-11-23); `[Wn]` points to section 9. The page was read through an automated summariser, not by a human; wording is paraphrased.
- **FROM MEMORY**: general knowledge, a search-result snippet whose page was not opened, or a claim sourced in `docs/BENCHMARK-GPS.md` on 2026-11-21 and not re-read today (then written `FROM MEMORY (BENCH [Sn])`). Do not use these as public arguments without a check.

Limits of this research: no app was installed or driven; nothing here is a test. Vendor pages describe intentions, not road behaviour. Several pages refused automated reading (HERE product page 403, Android Authority 403, Sécurité routière page returned an empty body, one Magic Earth URL 404). Prices change by country and date.

Roadly status words are those of `FEATURES.md` (fonctionnelle, en cours, bloquée, non commencée). Almost everything in Roadly is "tested on JVM, not verified while driving" (`FEATURES.md` header): the quality-gap column is about design and data, never about proven road behaviour.

Note on `FEATURES.md` consistency, found while cross-reading: section 7 still lists "Ralentisseurs: non commencée", section 4 "Itinéraire économique: non commencée", section 5 "Routes coupées évitées: bloquée" and section 7 "Bornes de recharge: bloquée", while section 12 lists the same functions as "fonctionnelle" (1.1 to 1.3). The file contradicts itself; section 12 and the source files (`core/routing/ClosureAwareRoutingProvider.kt`, `core/routing/FuelSpeedModel.kt`) show the newer state. This should be cleaned so that the public feature list is not weaker than the product.

## 1. Competitor profiles (what each one is really good at)

| App | Business model and data | Core strength | Known weakness |
|---|---|---|---|
| Google Maps | Free, account-based, own map and probe data | Live traffic and ETA, search, offline driving directions inside a downloaded area. Offline: no traffic, no alternate routes, no transit/walking/cycling; download needs a signed-in account; maps expire and auto-update on Wi-Fi - VERIFIED [W1]. Fuel-efficient route from NREL and EEA models (engine type gas/diesel, hybrid, electric), proposed when the arrival time is about the same - VERIFIED [W2]. Reports of crashes, police, construction and "mobile speed camera"; lane indication "not available everywhere" - VERIFIED [W3] | Privacy; vague exit wording and sudden reroutes - FROM MEMORY (BENCH [S13][S15][S16]) |
| Waze | Free, ads, community reports, Google-owned | Community traffic and hazards. July 2026: personalised routes from past trips, "less chatty" mode, conversational map reports checked by local editors, Gemini destination search (beta), motorcycle mode in 7 countries, France not among them - VERIFIED [W4]. Speed bump, sharp curve, toll booth alerts and emergency-vehicle alerts (France cited) - FROM MEMORY (search snippet, page not opened) | Aggressive rerouting, late prompts - FROM MEMORY (BENCH [S21][S22][S23]); no real offline mode - FROM MEMORY |
| TomTom app | Free download, own map and traffic | Live traffic, roadworks, closures and hazards; speed-camera database "150K+" in Europe; EV profile and charging search on Android only - VERIFIED [W5]. The page does not state offline maps, Android Auto, ads or account rules - VERIFIED [W5] (absence on the page, not absence in the app) | Product line confusion (GO, GO Expert, AmiGO, new app) - FROM MEMORY (BENCH [S26]) |
| Sygic | Paid: Premium+ subscription | Offline 3D maps, speed-camera and speed-limit warnings, fuel prices, parking, CarPlay and Android Auto, motorbike mode - VERIFIED [W6]. Premium+ lists 15 items including voice-guided navigation, offline 3D maps, lane guidance, traffic, sign recognition, Real View, head-up display, dashcam, cockpit, fuel prices, route sharing - VERIFIED [W7] | Voice guidance itself sits in the paid list - VERIFIED [W7]; lifetime-licence disputes - FROM MEMORY (BENCH [S29]) |
| HERE WeGo | Free, own map | Offline maps in many countries, traffic-aware routing, lane and sign guidance (partly in the paid Pro tier) - FROM MEMORY (search snippets; product page refused the fetch) | Weak voice, guidance cancelled when going offline without maps - FROM MEMORY (BENCH [S27][S28]) |
| Apple Maps | Free, iOS only | Speed limits and nearby speed cameras, lane guidance, 3D road-level view at complex intersections, drawn turn lanes, medians and crosswalks, EV routing with charge level and elevation, incident and speed-check reports, random rotating identifiers for navigation data - VERIFIED [W8] | iOS only; not a competitor on Android, only a source of concepts |
| Garmin (Drive, dēzl) | Hardware | "Driver awareness" alerts: school zone, speed limit reduced, wrong way on a one-way street, level crossing, animal crossing, bends, slower traffic, construction zone, lane closure, break planning, plus truck alerts (no lorries, grounding, lateral wind, narrow road, steep hill, borders) - VERIFIED [W9] (dēzl manual; the Drive line has a similar list - FROM MEMORY). Photo-real junction view - FROM MEMORY (BENCH [S33]) | Separate device, map updates by cable or Wi-Fi - FROM MEMORY |
| Organic Maps | Free, open source, OSM | Fully offline search, routing and voice guidance; car, walking, cycling, public transport; multi-stop with automatic order; track recording; KML/KMZ/GPX/GeoJSON import and export; CarPlay and Android Auto; no ads, no tracking, no registration - VERIFIED [W10]. The page mentions neither traffic nor speed cameras - VERIFIED [W10] | Lane guidance still weak - FROM MEMORY (BENCH [S46]) |
| OsmAnd | Freemium, open source, OSM | Offline navigation in the free tier (7 map downloads), Android Auto in the Play version, ad-free; Maps+ 69.99 EUR lifetime or 14.99 EUR/year; Pro 5.99 EUR/month or 39.99 EUR/year (3D relief, hourly updates, weather, OBD-II) - VERIFIED [W11]. Voice: street names, exit numbers, tunnels, traffic warnings, pedestrian crossings, speed cameras (removable), speed-limit tolerance, GPS lost and recovered, off-route; announcement timing Normal 1.0 / Early 1.5 / Late 0.5 / Very late 0.25; choice of audio output stream on Android - VERIFIED [W12] | Complex settings; roundabout exit errors from data - FROM MEMORY (BENCH [S44]) |
| Magic Earth | Freemium since 2025 | Offline navigation, crowd-sourced traffic, CarPlay, 3D maps, car/truck/bike/pedestrian/transit routing, "privacy first" - VERIFIED [W13]. A Premium licence is sold; the page gives no price and no free/paid split - VERIFIED [W13] | Trust lost when features moved behind payment - FROM MEMORY (BENCH [S48]) |
| Coyote | Paid subscription, community | Danger-zone alerts, fixed and mobile camera and red-light alerts as described by the listing, live traffic with alternate routes, speed limits with overspeed warnings, recommended speed in dangerous bends, CarPlay on Premium - VERIFIED [W14]. In-app prices listed: Classic 9.99 EUR and 109.99 EUR, Premium 14.99 EUR and 159.99 EUR - VERIFIED [W14]. Data linked to the user: purchases, contact info, contacts, search history, identifiers, usage - VERIFIED [W14] | Price; account and tracking |

## 2. Feature comparison

Columns: problem solved; how competitors solve it; Roadly today (with repository evidence); quality gap; can Roadly do better with open data and no account.

### 2.1 Guidance

| # | Feature | Problem solved | Competitors | Roadly | Gap | Better with open data, no account? |
|---|---|---|---|---|---|---|
| G1 | Lane guidance | Being in the wrong lane at an exit or a multi-lane junction | Google: lane shown, "not available everywhere" - VERIFIED [W3]. Apple: lane guidance for turns and exits - VERIFIED [W8]. Sygic: paid - VERIFIED [W7]. HERE: partly Pro - FROM MEMORY | "en cours": decoding and display exist (`core/routing/.../ValhallaLanes.kt`, `feature/navigation/.../LaneGuidanceView.kt`), but the public FOSSGIS Valhalla returns no lanes (`FEATURES.md` section 1) | Large in practice: the feature is invisible on the default server | Yes for data (`turn:lanes` in OSM); it needs a recent self-hosted Valhalla (`docs/VALHALLA-HEBERGEMENT.md`). Until then the UI must not suggest lanes exist |
| G2 | Junction view | Understanding a complex interchange in one glance | Apple: 3D road-level view at complex intersections - VERIFIED [W8]. Garmin photo-real, Sygic junction view, TomTom exit preview - FROM MEMORY (BENCH [S25][S29][S33]) | Present: GLES3 junction view built from real Valhalla and tile data (`core/map/.../junction/*`, `feature/navigation/.../JunctionPanel.kt`, `docs/JUNCTION-3D.md`); never seen on a device | Unknown until driven; risk of overload (BMW evaluation - FROM MEMORY (BENCH [S36])) | Yes, already data-driven and not pre-rendered images. Keep it to one arrow |
| G3 | Roundabouts | Wrong exit taken | Waze switches wording by geometry - FROM MEMORY (BENCH [S17]); many apps announce a wrong exit number - FROM MEMORY (BENCH [S31][S37][S44]) | Present: exit badge and a live roundabout mode (`core/navigation/.../RoundaboutGeometry.kt`, `RoundaboutProgress.kt`, `RoundaboutResolver.kt`, `feature/navigation/.../RoundaboutModePanel.kt`) | Possible lead: a live count of passed exits was not found in any competitor (BENCH section 3, itself unverified) | Yes. Differentiator if voice, badge and drawing always use the same value |
| G4 | Landmark directions | "In 300 m" is hard to judge | Google with Gemini, US first - FROM MEMORY (BENCH [S8]); Garmin Real Directions - FROM MEMORY (BENCH [S33]) | Present for traffic lights: "Au feu, tournez..." (`core/navigation/.../TrafficLightCues.kt`, `FEATURES.md` section 12) | Narrower (lights only) but honest and available in France | Yes: OSM lights, bridges, tunnels, fuel stations. Refuse shop names (stale data) |
| G5 | Voice timing | Prompts arriving too late, the top complaint across apps - FROM MEMORY (BENCH [S21][S29][S37]) | OsmAnd: one multiplier setting Early/Normal/Late/Very late - VERIFIED [W12] | Three distance tiers by speed band (`FEATURES.md` section 1); progressive voice (`docs/GUIDAGE-INTELLIGENT.md`). No early/normal/late user setting found in the source (keyword search, 0 match) | Medium: no user control | Yes, pure logic |
| G6 | Less chatty voice | Fatigue on known roads | Waze "less chatty", July 2026 - VERIFIED [W4] | Present (`FEATURES.md` section 12, 1.3) | Parity | Done |
| G7 | Audio routing | Start of a prompt cut on Bluetooth; intercom volume | OsmAnd: choose output stream, pause music - VERIFIED [W12] | Audio focus handled in `core/navigation/.../AndroidSpeechService.kt`, queue in `SpeechQueue.kt`, arbitration in `VoiceArbiter.kt`; no stream choice setting found | Small to medium; matters for scooter and motorbike with intercom | Yes |
| G8 | Tunnel and GPS loss | Guidance freezes underground | OsmAnd announces GPS lost and recovered - VERIFIED [W12] | Present: extrapolation on the polyline, "GPS perdu" badge (`FEATURES.md` section 1) | Parity on paper | Yes |
| G9 | Sharp curve and speed-bump alerts | Surprise at speed | Garmin bends alert - VERIFIED [W9]; Coyote recommended speed in bends - VERIFIED [W14]; Waze - FROM MEMORY | Present (`core/navigation/.../CurveDetector.kt`, `FEATURES.md` section 12) | Roadly gives no recommended speed; correct, since no open source publishes one | Yes; never invent an advisory speed |
| G10 | Driver awareness alerts | School zones, level crossings, wrong way, animal crossing | Garmin: 17 alert types - VERIFIED [W9]; OsmAnd pedestrian crossings - VERIFIED [W12] | Absent for schools and wrong-way (0 source match); level crossings only as an enforcement-equipment kind (`core/radar/.../RadarEngine.kt`) | Medium. School zone and level crossing are cheap and safety-relevant | Yes: OSM `amenity=school`, `railway=level_crossing`. Keep volume low (spam risk) |

### 2.2 Traffic, incidents, rerouting

| # | Feature | Problem solved | Competitors | Roadly | Gap | Better with open data, no account? |
|---|---|---|---|---|---|---|
| T1 | Live traffic speed and ETA | Knowing the real arrival time | Google, Waze, TomTom, Coyote, Magic Earth all have probe or community traffic - VERIFIED [W1][W4][W5][W13][W14] for existence | Absent. Official Bison Futé incidents on national roads only, community reports if the operator configures a backend (`core/data/.../traffic/TrafficRepository.kt`, `FEATURES.md` section 5) | The largest gap for a daily commuter | No. No open probe-speed source exists in France. Roadly must say "ETA without traffic" and never colour roads as if it knew |
| T2 | Reroute around a jam | Losing 20 minutes | Same apps; TomTom iPhone adjusts the route to live traffic - FROM MEMORY (search snippet) | Closed roads avoided (`core/routing/.../ClosureAwareRoutingProvider.kt`); no jam detour | Large | Partly: official closures and roadworks yes; jams no |
| T3 | Calm rerouting | Being sent through side streets | Waze is the counter-example - FROM MEMORY (BENCH [S22]) | Off-route thresholds and a 10 s rate limit (`FEATURES.md` section 1) | Roadly is calmer by construction, since it has no traffic to chase | Yes: keep hysteresis as a stated product rule |
| T4 | Incident reporting | Sharing a hazard | Waze, Google (crash, police, construction, mobile camera) - VERIFIED [W3]; Apple (accidents, hazards, speed checks) - VERIFIED [W8] | Client with 9 kinds, none about police or cameras (`core/model/.../CommunityReport.kt`); works only with an operator backend | A community cannot be bought; with few users the layer is empty | Only official data is credible at small scale. An empty community layer must say it is empty |
| T5 | Personalised routes | The app ignores the way the driver always goes | Waze personalised navigation, July 2026 - VERIFIED [W4] | Absent | Medium for commuters | Yes, and better: learned on the device from the local trip history, no account |

### 2.3 Speed and enforcement

| # | Feature | Problem solved | Competitors | Roadly | Gap | Better with open data, no account? |
|---|---|---|---|---|---|---|
| S1 | Speed limit display and overspeed alert | Fines, safety | Apple, Sygic, Coyote, OsmAnd - VERIFIED [W8][W6][W14][W12] | Present: route profile from `trace_attributes`, next limit, drop announced, rain reduction (`FEATURES.md` section 1) | Coverage depends on OSM `maxspeed`; Roadly shows "—" when unknown, which is the honest behaviour | Yes |
| S2 | Speed-camera warnings | Fines | Coyote: danger zones - VERIFIED [W14]; TomTom: camera database - VERIFIED [W5]; Apple: nearby speed cameras - VERIFIED [W8] (country behaviour not checked) | Danger zones only, from the official list, never a point (`core/radar/.../RadarEngine.kt`, `FEATURES.md` section 6) | No mobile-control information (needs a community) | Yes for fixed equipment, with the official list. See section 8 for the legal frame |
| S3 | Free drive alerts | Alerts without a destination | Coyote's main mode - FROM MEMORY | Present (`core/navigation/.../FreeDrive.kt`, `feature/navigation/.../FreeDriveScreen.kt`) | Parity in concept, unproven on road | Yes |

### 2.4 Route planning and costs

| # | Feature | Problem solved | Competitors | Roadly | Gap | Better with open data, no account? |
|---|---|---|---|---|---|---|
| R1 | Fuel-efficient route | Fuel cost | Google: NREL and EEA model, hills, stop-and-go, road type - VERIFIED [W2] | Present: `core/routing/.../FuelSpeedModel.kt`, badge from 5 % saving | Roadly ignores slope and stop-and-go; a simpler model | Partly: elevation is open (Valhalla `height`); traffic is not |
| R2 | Fuel prices on route | Cheapest stop | Sygic fuel prices (paid) - VERIFIED [W6][W7]; Waze Gemini "cheapest gas station nearby" (beta) - VERIFIED [W4] | Present with official prices and freshness (`FEATURES.md` sections 7 and 12) | Roadly is ahead in France: official daily feed, no account | Yes, already |
| R3 | EV: charge at arrival, chargers on route | Range anxiety | Apple: charge level, elevation, compatible stops (compatible vehicle) - VERIFIED [W8]; TomTom EV profile, Android only - VERIFIED [W5] | Present: estimated battery, national IRVE base, fast chargers along the route, out-of-service state with reading date (`FEATURES.md` section 12) | No automatic charge-stop planning; no real battery reading; availability data often hours old (`docs/COMPARATIF.md`) | Yes for planning stops; live availability stays limited by the public feed |
| R4 | Toll cost | Trip budget | Google shows toll prices in some countries - FROM MEMORY | "bloquée": no public price source (`FEATURES.md` section 4) | Real gap for motorway users | No clean source today. Show "toll road, price unknown"; never estimate |
| R5 | Low-emission zones and Crit'Air | Fine at a ZFE boundary | Not found on any page read today; competitor state unknown | Present: national base, verdict by sticker, date and hours (`core/data/.../zfe/*`) | Roadly ahead | Yes, a French open-data strength |
| R6 | Free-flow toll reminder | Forgotten payment within 72 h | Not found on any page read today | Present (`FEATURES.md` section 12) | Roadly ahead | Yes |
| R7 | Multi-stop and optimisation | Rounds, errands | Organic Maps: multi-stop with automatic order - VERIFIED [W10] | Present: 10 stops, optimised order (`FEATURES.md` section 8) | Parity | Yes |
| R8 | Opening hours of places | Arriving at a closed shop or station | Waze Gemini search "open coffee shop" (beta) - VERIFIED [W4]; Google - FROM MEMORY | Absent for places ("non commencée", `FEATURES.md` section 3); the `opening_hours` parser exists for ZFE only (`core/data/.../zfe/ZfeRules.kt`) | Small effort, daily value | Yes: OSM `opening_hours`, parser to reuse |
| R9 | Parking near destination, walk to the door | Last 300 m | Sygic parking - VERIFIED [W6] | Parked-car position saved; no parking search at destination, no pedestrian leg (`FEATURES.md` section 9) | Medium | Yes: OSM parkings and Valhalla `pedestrian`; no live occupancy without city feeds |

### 2.5 Offline, platform, trust

| # | Feature | Problem solved | Competitors | Roadly | Gap | Better with open data, no account? |
|---|---|---|---|---|---|---|
| O1 | Offline maps | No network in a valley, abroad, underground | Google: area download, account needed - VERIFIED [W1]; Organic Maps, OsmAnd, Sygic, Magic Earth: full offline - VERIFIED [W10][W11][W6][W13] | Tiles of the planned route only (`core/map/.../OfflineMapDownloader.kt`) | Large | Yes, and without an account (Google requires one) |
| O2 | Offline routing and rerouting | Missed exit with no network means no guidance | Organic Maps, OsmAnd offline routing - VERIFIED [W10][W11]; Google offline driving inside the area, no alternates - VERIFIED [W1] | Absent: calculation and recalculation are online (`docs/COMPARATIF.md` gap 3) | The most serious reliability gap: a network hole plus a missed turn leaves the driver without a route | Yes but heavy (embedded Valhalla and regional tiles). Cheap first step: keep the stored route, guide back to it, and say clearly that recalculation is unavailable |
| O3 | Android Auto | Phone stays in the pocket | Organic Maps, OsmAnd (Play version), Sygic - VERIFIED [W10][W11][W6]; Coyote lists CarPlay on Premium - VERIFIED [W14] | Code delivered (`feature/car/*`, `docs/ANDROID-AUTO.md`), outside the Play Store it needs "unknown sources" in Android Auto | Distribution, not features | Depends on Play publication, not on data |
| O4 | Head-up display, dashcam, AR view, sign recognition | Eyes on the road, evidence | Sygic Premium+ - VERIFIED [W7] | Absent | Low value for the target user; see refusals | Not a data question |
| O5 | GPX import and track export | Planned trips, sharing | Organic Maps: KML/KMZ/GPX/GeoJSON - VERIFIED [W10]; OsmAnd GPX - VERIFIED [W11] | Import "non commencée" (`FEATURES.md` section 1); GPX exists only for replay and simulation (`core/location/.../LocationReplay.kt`) | Small | Yes |
| O6 | Privacy and account | Being tracked to drive | Organic Maps: no tracking, no registration - VERIFIED [W10]; Apple: rotating identifiers - VERIFIED [W8]; Coyote: identifiers used for tracking, contacts and search history linked - VERIFIED [W14]; Google offline needs sign-in - VERIFIED [W1] | No account, no tracker (`PRIVACY.md`); requests still go to public services with the coordinates (`docs/SERVICES.md`) | Roadly ahead of the commercial apps, behind Organic Maps on network exposure (Organic Maps works with no request at all) | Yes |
| O7 | Price model | Paying to hear "turn left" | Sygic lists voice guidance in the paid tier - VERIFIED [W7]; Coyote 109.99 to 159.99 EUR in-app - VERIFIED [W14]; OsmAnd offline free up to 7 maps - VERIFIED [W11] | Everything included; `Entitlements` and a Roadly+ screen exist with no store (`FEATURES.md` section 13) | Roadly ahead today | Product rule: guidance, voice, safety alerts never paid |

## 3. Ten differentiators Roadly should own

1. **A legal French enforcement warning from the official list, on the device, with no account.** Danger zones only, direction-filtered, with a confidence score (`core/radar`). Coyote sells this for 110 to 160 EUR in-app (VERIFIED [W14]).
2. **ZFE and Crit'Air verdict by vehicle, date and hour.** Not found on any competitor page read today.
3. **Official fuel prices along the route, with freshness shown**, and the cheapest station added as a stop. Sygic charges for fuel prices (VERIFIED [W7]).
4. **Free-flow toll reminder (72 h)** and toll booth announcements.
5. **Honesty as a feature**: "—" when a limit is unknown, "ETA without traffic", date of the last charger reading, "allowed according to the data" for scooters. No competitor page read today describes how it signals missing data.
6. **Roundabouts done right**: one value for voice, badge and drawing, plus a live count of passed exits (`RoundaboutProgress.kt`). The most reported defect across apps is voice contradicting the screen (FROM MEMORY, BENCH).
7. **Data-driven junction view on open data**, free. Comparable views are in paid tiers (Sygic, VERIFIED [W7]) or on hardware (Garmin, FROM MEMORY).
8. **Voice commands interpreted on the phone**, no AI service, no key (`feature/voice`). Waze and Google move this to cloud assistants (VERIFIED [W4]).
9. **Electric scooter mode with a French regulatory check (R412-43-1)**, lane-type classification and range estimate (`core/scooter`, `docs/SCOOTER.md`). No page read today offers one; Waze's motorcycle mode is not available in France (VERIFIED [W4]).
10. **Nothing essential ever paid, open source, no tracker**: the opposite of Sygic (voice in the paid list, VERIFIED [W7]) and of Magic Earth's switch to premium (FROM MEMORY, BENCH [S48]).

## 4. Ten gaps to close, ordered by value for a daily driver in France

1. **Guidance that survives a network loss.** Keep the active route and its tiles, keep guiding, detect off-route, guide back to the stored line, and say that recalculation is unavailable. Later: embedded offline routing. Competitors: Organic Maps, OsmAnd, Google (VERIFIED [W10][W11][W1]).
2. **Lane guidance that really shows.** Needs a Valhalla instance that returns lanes; hide the lane strip when the server returns none. (Google, Apple: VERIFIED [W3][W8].)
3. **Traffic honesty and the best open substitute.** No open probe data: label every ETA "sans trafic", extend official incidents beyond national roads where an open DATEX II feed exists (to be checked, not verified today), and use closures and roadworks for rerouting.
4. **Downloadable regional maps without an account** (department or region), beyond the tiles of one trip.
5. **Announcement timing setting (early / normal / late)** and an audio output choice, as OsmAnd does (VERIFIED [W12]). One setting, not a forest.
6. **Opening hours of places and stations**, reusing the existing `opening_hours` parser.
7. **Learned usual routes, on the device**, from the local trip history (Waze does it with an account, VERIFIED [W4]).
8. **Safety context alerts from OSM**: school zone at school hours, level crossing; one short tone, off by default above a density threshold (Garmin, VERIFIED [W9]).
9. **Last 300 m**: parking near the destination and a pedestrian leg from the parked car (Sygic parking, VERIFIED [W6]).
10. **Android Auto voice commands and Play distribution**, so that the car screen works without the "unknown sources" switch (`docs/COMPARATIF.md` gap 5, `docs/ANDROID-AUTO.md`).

Not in the list on purpose: toll prices (no clean source), live charger availability (feed too stale), community reports (empty without scale).

## 5. Features to refuse, with the reason

| Feature | Seen at | Reason to refuse |
|---|---|---|
| Exact position of speed cameras, or a zone whose end reveals the point | TomTom and Apple pages speak of "speed cameras" (VERIFIED [W5][W8]) | Forbidden in France (section 8); `RadarEngine.kt` already randomises the trailing part of the zone for this reason |
| Community reports of police or roadside checks | Google, Apple (VERIFIED [W3][W8]) | Would bring the operator under article L130-11 (prefect bans to apply in real time, criminal penalty), needs a moderated community and a backend |
| Coloured traffic layer or "traffic-aware ETA" without probe data | All commercial apps | Product rule: no invented data |
| AI assistant in the cloud for search or directions | Waze and Google with Gemini (VERIFIED [W4]) | Needs an account or key, sends speech and position to a third party; the local parser already covers driving needs |
| Landmarks from shop names | Google - FROM MEMORY | OSM shop data goes stale; a wrong landmark is worse than a distance |
| Dashcam, AR "real view", sign recognition by camera | Sygic Premium+ (VERIFIED [W7]) | Heavy, heats the phone, video of third parties raises GDPR questions, no link with the core promise |
| Windshield-reflection HUD | Sygic (VERIFIED [W7]) | Poor legibility by day; Android Auto and picture-in-picture cover the need |
| Gamification pushed while driving (leagues, challenges) | Waze - FROM MEMORY | Distraction and an account; keep local trophies out of the driving screens |
| Other drivers shown on the map | Waze - FROM MEMORY | Privacy, needs scale and a server |
| Ads, sponsored pins, paid voice or paid safety alerts | Waze (ads, FROM MEMORY), Sygic (VERIFIED [W7]) | Breaks trust; see Magic Earth (FROM MEMORY) |
| Advisory speed in bends | Coyote (VERIFIED [W14]) | No open source for it; an invented advisory speed is a safety liability |
| Public transport, full walking and cycling navigation | Google, Organic Maps (VERIFIED [W10]) | Out of scope for a driving app; others do it well for free |
| Truck-specific alerts (grounding, lateral wind) | Garmin dēzl (VERIFIED [W9]) | OSM coverage too thin to be reliable; a false sense of safety for heavy vehicles |

## 6. Verified as consistent between Roadly documents and code (short)

- No community report kind concerns police or enforcement: `core/model/.../CommunityReport.kt` lists ACCIDENT, JAM, OBSTACLE, CLOSED, ROADWORK, WEATHER, POTHOLE, WORK_LIGHT, HAZARD.
- Danger zone reference lengths in code: 300 m urban, red light and level crossing, 2 km on road, 4 km on fast roads (`core/radar/.../RadarEngine.kt` lines 39 to 47), matching `FEATURES.md` section 6.
- The files cited in section 2 exist in the tree (checked with `git ls-files`). Their behaviour was not executed or reviewed here.

## 7. Not verifiable here

- Any real behaviour of any app on the road, in France or elsewhere.
- Whether TomTom and Apple replace camera points by zones in France (both pages speak of cameras globally).
- Waze alerts for speed bumps, curves, tolls and emergency vehicles in France: page refused the fetch; search snippets only.
- HERE WeGo current feature and price split: product page refused the fetch.
- Magic Earth and Sygic prices: not on the pages read.
- Google Maps speed-limit and speedometer coverage in France: the page read does not cover it.
- Existence of an open DATEX II feed for conceded motorways or departmental roads.
- The exact wording of article R413-15: the Légifrance page was read through a summariser that would not quote it; the structure (paragraphs I to V) is reported in section 8.

## 8. Legal note: speed-camera warnings in France

This is a summary of sources, not legal advice. A lawyer must confirm before any public release that names this function.

**The rule.** Article R413-15 of the Code de la route, version in force since 5 January 2012, modified by décret n° 2012-3 du 3 janvier 2012, art. 22 - VERIFIED [W15] (page read today; text paraphrased, not quoted):

- I. Holding, carrying or using a device or product able to detect the presence of, or to disturb, equipment that records traffic offences, or to help evade it: fifth-class contravention.
- II. The device is seized; a vehicle it is fitted to may be seized.
- III. Additional penalties: licence suspension up to three years, confiscation of the device, confiscation of the vehicle if the device is fitted to it.
- IV. Automatic loss of six licence points.
- V. The same provisions apply to devices or products that warn or inform of the **location** of such equipment.

Fine level, "up to 1,500 EUR" (3,000 EUR for a repeat offence): FROM MEMORY and secondary sources [W17]; the article itself says "fifth class".

**What follows for an app.** Paragraph V is why an app may not show or announce where a camera is. The accepted practice since 2011 is the "assistant d'aide à la conduite" that signals a **danger zone** containing, or not, an enforcement device, without locating it - FROM MEMORY (protocol of 2011 between the State and the association of manufacturers, AFFTAC; the official Sécurité routière page [W18] returned no body today). Usual zone lengths: 4 km on motorways, 2 km outside built-up areas, 300 m in built-up areas - FROM MEMORY. A secondary source read today gives 500 m / 2 km / 4 km and states that these distances are **not set by regulation** - VERIFIED [W17] (secondary source). Consequence: the lengths in `RadarEngine.kt` are a practice, not a legal safe harbour; what the article forbids is revealing the location.

**Rules Roadly should keep, everywhere (phone, voice, Android Auto, notifications, logs, exports):**

1. Never a point, an icon at the equipment, a distance to the equipment, or a countdown that ends at it.
2. A zone must not reveal the point by its geometry: no fixed offset between the zone end and the equipment (already handled in `RadarEngine.kt`, comment at line 29), no zone so short that it equals a point.
3. Wording: "zone de danger" or "zone de vigilance", never "radar" in an alert. The settings entry "Radars" (`FEATURES.md` section 6, "Réglages › Radars") deserves a second look for the same reason.
4. The data file shipped or downloaded contains equipment coordinates (official list): it must not be displayable, exportable or readable through an exported component.
5. Other countries: the code disables alerts for Switzerland and Germany (`RadarRegulation`), with no country geofence (`FEATURES.md` section 6). Rules abroad were not researched today - FROM MEMORY that both countries forbid such warnings to the driver.

**Police and roadside checks (a different rule).** Article L130-11 of the Code de la route (created by the law of 24 December 2019) lets the administrative authority order operators of electronic driving-aid or navigation services to stop rebroadcasting user messages during certain checks that involve stopping vehicles: alcohol and drug tests, some identity checks and searches, searches for serious offences. Maximum 2 hours for alcohol or drug checks, 12 hours for the others; radius up to 10 km outside built-up areas and 2 km inside. Speed checks are not in the list. Article L130-12 punishes an operator who breaches a notified ban with two years' imprisonment and a 30,000 EUR fine. The Conseil constitutionnel (decision n° 2021-948 QPC, 24 November 2021) upheld the scheme and struck only the words limiting the safety-event exception to the national road network - VERIFIED [W16]. Application decree n° 2021-468 of 19 April 2021, in force 1 November 2021 - VERIFIED [W17] (secondary source).

Consequence for Roadly: today no report kind concerns police checks, so this scheme does not bite. Adding a "police" or "contrôle" report kind would make the operator a regulated service with real-time obligations. This is the reason for the refusal in section 5.

## 9. Sources read today (2026-11-23)

- [W1] Google Maps Help, offline maps: https://support.google.com/maps/answer/6291838?hl=en
- [W2] Google Maps Help, fuel-efficient routes: https://support.google.com/maps/answer/11470237?hl=en
- [W3] Google Maps Help, navigation on Android: https://support.google.com/maps/answer/3273406?hl=en
- [W4] Google blog, Waze updates of 13 July 2026: https://blog.google/waze/waze-updates-gemini-motorcycle-mode/
- [W5] TomTom app product page: https://www.tomtom.com/en_gb/navigation/mobile-apps/tomtom-app/
- [W6] Sygic GPS Navigation product page: https://www.sygic.com/gps-navigation
- [W7] Sygic, Premium+ subscription: https://sygic.com/what-is/premium-subscription
- [W8] Apple Maps product page: https://www.apple.com/maps/
- [W9] Garmin dēzl OTR820/OTR1020/LGV820/LGV1020 owner's manual, driver awareness features: https://www8.garmin.com/manuals/webhelp/GUID-8C456C2C-AB23-481B-83A8-648090650209/EN-GB/GUID-85AD37A2-8BDE-4F38-9629-6035CAD0E120.html
- [W10] Organic Maps home page: https://organicmaps.app/
- [W11] OsmAnd documentation, purchases on Android: https://osmand.net/docs/user/purchases/android/
- [W12] OsmAnd documentation, voice navigation: https://osmand.net/docs/user/navigation/guidance/voice-navigation/
- [W13] Magic Earth home page: https://www.magicearth.com/
- [W14] App Store France listing of the Coyote app: https://apps.apple.com/fr/app/id367345773
- [W15] Légifrance, Code de la route, article R413-15: https://www.legifrance.gouv.fr/codes/article_lc/LEGIARTI000025111528/
- [W16] Conseil constitutionnel, décision n° 2021-948 QPC du 24 novembre 2021: https://www.conseil-constitutionnel.fr/decision/2021/2021948QPC.htm
- [W17] LegiPermis (secondary source), radar detectors and warning devices: https://www.legipermis.com/infractions/detecteur-de-radar.html

Fetched without usable content (not counted as verified):

- [W18] Sécurité routière, "Avertisseurs de contrôle radar" (empty body): https://www.securite-routiere.gouv.fr/radars/radars-et-sanctions/avertisseurs-de-controle-radar
- HERE WeGo product page (HTTP 403): https://www.here.com/products/wego
- Android Authority, five Waze features (HTTP 403): https://www.androidauthority.com/five-new-waze-features-3634645/
- Magic Earth features page (HTTP 404): https://www.magicearth.com/features/

Earlier sources, not re-read today: sections 4 and 5 of `docs/BENCHMARK-GPS.md` (numbers [S1] to [S54]) and the source list of `docs/COMPARATIF.md`.
