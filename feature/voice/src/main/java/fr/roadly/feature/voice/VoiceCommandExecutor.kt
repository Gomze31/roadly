package fr.roadly.feature.voice

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Formatters
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.community.CommunityRepository
import fr.roadly.core.data.repository.FavoritesRepository
import fr.roadly.core.data.repository.UserPreferencesRepository
import fr.roadly.core.geocoding.GeocodingProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.location.LocationRepository
import fr.roadly.core.model.Place
import fr.roadly.core.model.ReportKind
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.navigation.AppNavigator
import fr.roadly.core.navigation.GuidanceActions
import fr.roadly.core.navigation.NavRequest
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.RouteOutlook
import fr.roadly.core.navigation.SpeechPriority
import fr.roadly.core.navigation.SpeechService
import fr.roadly.core.navigation.VoiceChannel
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/** Réponse à une commande : texte affiché et prononcé, et succès de l'action. */
data class VoiceReply(val text: String, val ok: Boolean = true)

/**
 * Exécute une commande vocale avec les services de l'application (guidage, préférences, favoris, signalements, recherche)
 * et prononce la réponse sur le canal « assistant » (qui laisse passer les annonces de guidage). Rien ne quitte le téléphone
 * à part les requêtes que l'action elle-même demande (calcul d'itinéraire, géocodage, signalement).
 */
@Singleton
class VoiceCommandExecutor @Inject constructor(
    private val session: NavigationSession,
    private val guidance: GuidanceActions,
    private val prefs: UserPreferencesRepository,
    private val favorites: FavoritesRepository,
    private val community: CommunityRepository,
    private val geocoder: GeocodingProvider,
    private val location: LocationRepository,
    private val navigator: AppNavigator,
    private val speech: SpeechService,
    private val profiles: fr.roadly.core.data.repository.VehicleProfileRepository,
    private val nearby: fr.roadly.core.geocoding.NearbyPoiProvider,
) {
    private data class Proposal(val route: java.lang.ref.WeakReference<fr.roadly.core.model.Route>,
        val place: Place, val deadline: Long, val along: Double)
    private var proposal: Proposal? = null

    suspend fun handle(text: String): VoiceReply {
        val intent = VoiceCommandParser.parse(text)
        if (intent != VoiceIntent.ConfirmStop) proposal = null
        val reply = try { run(intent) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            VoiceReply(VoiceReplies.failure(), ok = false)
        }
        speech.speak(reply.text, flush = false, priority = SpeechPriority.NORMAL, channel = VoiceChannel.ASSISTANT)
        return reply
    }

    private val guiding get() = session.state.value as? NavigationState.Guiding

    private suspend fun run(intent: VoiceIntent): VoiceReply = when (intent) {
        is VoiceIntent.Navigate -> navigate(intent.target)
        VoiceIntent.StopGuidance -> if (guiding == null) VoiceReply(VoiceReplies.NOT_GUIDING, ok = false) else { guidance.stop(); VoiceReply(VoiceReplies.STOPPED) }
        is VoiceIntent.Avoid -> avoid(intent)
        is VoiceIntent.Reminder -> guiding?.let {
            session.setArrivalReminder(intent.enable)
            VoiceReply(if (intent.enable) "Rappel activé dix minutes avant l’arrivée, si le son du guidage est actif." else "Rappel annulé.")
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        VoiceIntent.ReturnCost -> guiding?.let { g ->
            val v = profiles.profile.first()
            val price = v?.fuelPriceEur ?: 0.0
            if (v == null || price <= 0.0 || v.consumptionPer100 <= 0) VoiceReply("Indiquez le prix et la consommation dans le profil véhicule.", ok = false)
            else VoiceReply("Pour deux fois ce tracé, environ " + Formatters.euros(2 * g.route.distanceMeters / 100000 * v.consumptionPer100 * price) + " d’énergie, hors péages.")
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        is VoiceIntent.Deadline -> guiding?.let { g ->
            val now = java.time.ZonedDateTime.now()
            val target = now.toLocalDate().atStartOfDay(now.zone).withHour(intent.minutes / 60).withMinute(intent.minutes % 60)
            val deadline = if (target.isBefore(now)) target.plusDays(1) else target
            val gap = (deadline.toInstant().toEpochMilli() - g.etaEpochMs) / 60000
            VoiceReply(when {
                gap > 0 -> "Vous avez environ $gap minutes de marge."
                gap < 0 -> "Arrivée prévue avec ${-gap} minutes de retard."
                else -> "Arrivée prévue à une minute près de l’heure demandée."
            })
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        is VoiceIntent.FindStop -> proposeStop(intent)
        VoiceIntent.CancelStop -> { proposal = null; VoiceReply("Proposition annulée.") }
        VoiceIntent.ConfirmStop -> confirmStop()
        VoiceIntent.Lanes -> guiding?.let { g ->
            val advised = g.lanes.withIndex().filter { it.value.active }.map { it.index + 1 }
            if (g.gpsLost || g.rerouting || g.progress.distanceToNextManeuverM > 500 ||
                advised.isEmpty() || g.lanes.any { it.directions.isEmpty() }) VoiceReply("Voies conseillées indisponibles.", ok = false)
            else VoiceReply("Depuis la gauche, " + (if (advised.size == 1) "voie " else "voies ") +
                advised.joinToString(" et ") + " sur " + g.lanes.size + ".")
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        VoiceIntent.Comparison -> guiding?.let { g ->
            val typical = g.usual?.let { " Durée habituelle du trajet complet, ${(it.medianS + 30) / 60} minutes." }.orEmpty()
            val delta = g.scheduleDeltaS
            val change = when {
                delta == null -> "Écart indisponible."
                delta >= 60 -> "${delta / 60} minutes de retard sur le dernier calcul."
                delta <= -60 -> "${-delta / 60} minutes d’avance sur le dernier calcul."
                else -> "Moins d’une minute d’écart sur le dernier calcul."
            }
            val comparison = g.usualDeltaS?.let {
                when {
                    it >= 60 -> " Environ ${it / 60} minutes de plus que d’habitude."
                    it <= -60 -> " Environ ${-it / 60} minutes de moins que d’habitude."
                    else -> " Durée proche de vos habitudes."
                }
            }.orEmpty()
            VoiceReply(change + typical + comparison)
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        VoiceIntent.Traffic -> guiding?.let { g ->
            val gap = (g.scheduleDeltaS ?: 0) / 60
            val elapsed = if (gap > 0) " Vous avez déjà $gap minutes de retard sur le dernier calcul, pauses comprises." else ""
            val alternative = g.detour?.let { " Un détour pourrait gagner ${it.gainMinutes} minutes." }.orEmpty()
            val first = g.trafficDelay.sections.firstOrNull()?.let {
                " Premier ralentissement à ${it.distanceM.toInt()} mètres, vitesse mesurée ${it.speedKmh} kilomètres heure."
            }.orEmpty()
            VoiceReply("${g.trafficDelay.label.replace("+", "de ")} sur le trajet restant.$elapsed$first$alternative")
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        is VoiceIntent.Detour -> if (guiding?.detour == null) VoiceReply("Aucun détour proposé.", ok = false) else {
            session.answerDetour(intent.accept)
            VoiceReply(if (intent.accept) "Je vérifie le détour depuis votre position." else "Itinéraire conservé.")
        }
        VoiceIntent.ArrivalTime -> guiding?.let { VoiceReply(VoiceReplies.arrival(it.etaEpochMs, it.progress.remainingDurationS, ZoneId.systemDefault())) } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        VoiceIntent.Remaining -> guiding?.let { VoiceReply(VoiceReplies.remaining(it.progress.remainingDistanceM, it.progress.remainingDurationS)) } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        VoiceIntent.NextInstruction -> guiding?.let { g ->
            val m = g.route.maneuvers.getOrNull(g.progress.nextManeuverIndex)
            VoiceReply(if (m == null) VoiceReplies.NO_NEXT else VoiceReplies.next(g.progress.distanceToNextManeuverM, m.instruction))
        } ?: VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        VoiceIntent.SpeedLimit -> VoiceReply(VoiceReplies.speedLimit(guiding?.speedLimitKmh))
        // Questions sur le reste du trajet : lues dans le profil du tracé, jamais devinées (sans profil, la réponse le dit).
        VoiceIntent.NextSpeedLimit -> ahead { o, _ -> VoiceReply(VoiceReplies.nextLimit(o), ok = o.profileKnown) }
        VoiceIntent.TollsAhead -> ahead { o, _ -> VoiceReply(VoiceReplies.tolls(o), ok = o.profileKnown) }
        VoiceIntent.DangerZonesAhead -> ahead { o, _ -> VoiceReply(VoiceReplies.dangerZones(o)) }
        VoiceIntent.RouteSummary -> ahead { o, g -> VoiceReply(VoiceReplies.summary(g.progress.remainingDistanceM, g.progress.remainingDurationS, o)) }
        VoiceIntent.Recalculate -> if (guiding == null) VoiceReply(VoiceReplies.NOT_GUIDING, ok = false) else when (val r = guidance.recalculate()) {
            is Outcome.Success -> VoiceReply(VoiceReplies.recalculated(r.value.arrivalEpochMs, ZoneId.systemDefault()))
            is Outcome.Failure -> VoiceReply(VoiceReplies.routeFailed(r.error), ok = false)
        }
        is VoiceIntent.Report -> report(intent.kind)
        is VoiceIntent.Nearby -> { navigator.navigate(NavRequest.OpenSearch(intent.category.name)); VoiceReply(VoiceReplies.nearby(intent.category)) }
        is VoiceIntent.Mute -> { session.setMuted(intent.muted); VoiceReply(if (intent.muted) VoiceReplies.MUTED else VoiceReplies.UNMUTED) }
        VoiceIntent.Help -> VoiceReply(VoiceReplies.HELP)
        is VoiceIntent.Unknown -> VoiceReply(VoiceReplies.unknown(intent.text), ok = false)
    }

    /** Ce qui reste devant la voiture sur le tracé en cours ; hors guidage, la réponse habituelle. */
    private fun ahead(reply: (RouteOutlook, NavigationState.Guiding) -> VoiceReply): VoiceReply {
        val g = guiding ?: return VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        return reply(RouteOutlook.of(g.profile, g.hazards, g.progress.distanceAlongM), g)
    }

    private suspend fun proposeStop(intent: VoiceIntent.FindStop): VoiceReply {
        proposal = null
        val g = guiding ?: return VoiceReply(VoiceReplies.NOT_GUIDING, ok = false)
        val unavailable = VoiceReply("Aucune étape disponible sur ce trajet.", ok = false)
        if (g.gpsLost || g.rerouting) return unavailable
        val geo = fr.roadly.core.navigation.RouteGeometry(g.route.geometry)
        val from = g.progress.distanceAlongM
        val point = if (intent.arrival) geo.points.last() else geo.pointAt(from + 1800)
        val result = nearby.nearby(intent.category, point)
        if (result !is Outcome.Success) return VoiceReply("Recherche indisponible.", ok = false)
        val match = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            result.value.mapNotNull { place ->
                val p = geo.project(place.point) ?: return@mapNotNull null
                val distance = place.point.distanceTo(point)
                if (intent.arrival) {
                    if (distance > 800) return@mapNotNull null
                    Triple(place, geo.totalM, distance)
                } else {
                    if (p.offsetM > 400 || p.alongM - from !in 250.0..7000.0) return@mapNotNull null
                    Triple(place, p.alongM, p.alongM - from + p.offsetM * 3)
                }
            }.minByOrNull { it.third }
        } ?: return unavailable
        val current = guiding ?: return unavailable
        if (current.route !== g.route || current.gpsLost || current.rerouting ||
            current.progress.distanceAlongM >= match.second) return unavailable
        proposal = Proposal(java.lang.ref.WeakReference(g.route), match.first,
            android.os.SystemClock.elapsedRealtime() + 45000, match.second)
        val where = if (intent.arrival) "près de l’arrivée" else "près du trajet"
        return VoiceReply("${match.first.name.take(80)}, $where. Pour ajouter cet arrêt, dites confirme l’étape.")
    }

    private suspend fun confirmStop(): VoiceReply {
        val p = proposal
        proposal = null
        val g = guiding
        if (p == null || g == null || g.route !== p.route.get() || g.gpsLost || g.rerouting ||
            g.progress.distanceAlongM >= p.along || android.os.SystemClock.elapsedRealtime() > p.deadline)
            return VoiceReply("Aucune étape à confirmer.", ok = false)
        return when (val result = guidance.addStop(p.place)) {
            is Outcome.Success -> VoiceReply("Étape ajoutée.")
            is Outcome.Failure -> VoiceReply(VoiceReplies.routeFailed(result.error), ok = false)
        }
    }

    private suspend fun navigate(target: VoiceIntent.Target): VoiceReply {
        val place: Place = when (target) {
            VoiceIntent.Target.Home -> favorites.observeHome().first() ?: return VoiceReply(VoiceReplies.HOME_UNDEFINED, ok = false)
            VoiceIntent.Target.Work -> favorites.observeWork().first() ?: return VoiceReply(VoiceReplies.WORK_UNDEFINED, ok = false)
            is VoiceIntent.Target.Query -> when (val r = geocoder.search(target.text, near = location.lastKnown?.point, limit = 1)) {
                is Outcome.Success -> r.value.firstOrNull() ?: return VoiceReply(VoiceReplies.notFound(target.text), ok = false)
                is Outcome.Failure -> return VoiceReply(VoiceReplies.routeFailed(r.error), ok = false)
            }
        }
        val label = when (target) {
            VoiceIntent.Target.Home -> VoiceReplies.HOME
            VoiceIntent.Target.Work -> VoiceReplies.WORK
            is VoiceIntent.Target.Query -> place.name
        }
        return when (val r = guidance.startTo(place.copy(name = label))) {
            is Outcome.Success -> {
                navigator.navigate(NavRequest.OpenGuidance)
                VoiceReply(VoiceReplies.started(label, r.value.arrivalEpochMs, ZoneId.systemDefault()))
            }
            is Outcome.Failure -> VoiceReply(VoiceReplies.routeFailed(r.error), ok = false)
        }
    }

    private suspend fun avoid(intent: VoiceIntent.Avoid): VoiceReply {
        val current = prefs.routePreferences.first()
        val next = VoiceReplies.apply(current, intent.option, intent.enabled)
        if (next == current) return VoiceReply(VoiceReplies.avoidAlready(intent.option, intent.enabled))
        return when (val r = guidance.applyPreferences(next)) {
            is Outcome.Success -> {
                val before = r.value.before; val after = r.value.after
                VoiceReply(VoiceReplies.avoidDone(intent.option, intent.enabled, if (before != null && after != null) (after.arrivalEpochMs - before.arrivalEpochMs) / 60_000 else null))
            }
            is Outcome.Failure -> VoiceReply(VoiceReplies.avoidSavedRouteFailed(intent.option, intent.enabled), ok = false)
        }
    }

    private suspend fun report(kind: ReportKind): VoiceReply {
        if (!community.isConfigured.first()) return VoiceReply(VoiceReplies.COMMUNITY_OFF, ok = false)
        val fix = location.lastKnown ?: return VoiceReply(VoiceReplies.NO_POSITION, ok = false)
        return when (val r = community.report(kind, fix.point, fix.bearingDeg)) {
            is Outcome.Success -> VoiceReply(VoiceReplies.reported(kind))
            is Outcome.Failure -> VoiceReply(if (r.error == AppError.RateLimited) VoiceReplies.REPORT_RATE_LIMITED else VoiceReplies.REPORT_FAILED, ok = false)
        }
    }
}

/** Phrases des réponses (pures, testées). Écrites pour être prononcées : pas d'abréviation. */
object VoiceReplies {
    const val HOME = "Domicile"
    const val WORK = "Travail"
    const val NOT_GUIDING = "Aucun guidage en cours."
    const val STOPPED = "Guidage arrêté."
    const val NO_NEXT = "Plus de manœuvre avant l'arrivée."
    const val MUTED = "Annonces coupées. Dites « remets la voix » pour les réentendre."
    const val UNMUTED = "Annonces réactivées."
    const val HOME_UNDEFINED = "Votre domicile n'est pas défini. Touchez « Domicile » sur l'écran d'accueil pour le choisir."
    const val WORK_UNDEFINED = "Votre travail n'est pas défini. Touchez « Travail » sur l'écran d'accueil pour le choisir."
    const val COMMUNITY_OFF = "Les signalements ne sont pas activés : le service communautaire n'est pas configuré."
    const val NO_POSITION = "Position inconnue pour l'instant."
    const val REPORT_RATE_LIMITED = "Un signalement par minute au plus. Réessayez dans un instant."
    const val REPORT_FAILED = "Signalement impossible pour le moment."
    const val HELP = "Vous pouvez dire : rentrer à la maison, emmène-moi à une adresse, évite les péages, signale un accident, " +
        "à quelle heure j'arrive, combien il reste, quelle est la limitation, y a-t-il un péage, y a-t-il des zones de danger, " +
        "résumé du trajet, trouve une station, coupe la voix, arrête le guidage."
    /** Profil du tracé absent (pas encore chargé, hors ligne, serveur en échec) : inconnu, jamais « aucun ». */
    const val NO_PROFILE = "Je n'ai pas encore le détail de cet itinéraire : péages et limitations à venir inconnus."

    private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

    fun nextLimit(o: RouteOutlook): String {
        if (!o.profileKnown) return NO_PROFILE
        val next = o.nextLimit ?: return "Aucun changement de limitation connu sur le reste du trajet."
        return "Limitation à ${next.kmh} kilomètres heure dans ${spokenDistance(next.distanceM)}."
    }

    /** Gares à barrières et portiques en flux libre dits à part : les seconds se paient en ligne, après coup. */
    fun tolls(o: RouteOutlook): String {
        if (!o.profileKnown) return NO_PROFILE
        if (o.tolls == 0) return "Aucun péage connu sur le reste du trajet."
        val parts = listOfNotNull(
            plural(o.tollBooths, "gare de péage", "gares de péage").takeIf { o.tollBooths > 0 },
            (plural(o.freeFlowGantries, "portique en flux libre", "portiques en flux libre") + ", à payer en ligne").takeIf { o.freeFlowGantries > 0 },
        )
        val next = o.nextTollM?.let { spokenDistance(it) } ?: return "Il reste ${parts.joinToString(" et ")}."
        val where = when {
            o.tollBooths > 0 && o.freeFlowGantries > 0 -> "Le prochain péage est dans $next."
            o.tolls == 1 -> if (o.tollBooths == 1) "Elle est dans $next." else "Il est dans $next."
            o.tollBooths > 0 -> "La prochaine est dans $next."
            else -> "Le prochain est dans $next."
        }
        return "Il reste ${parts.joinToString(" et ")}. $where"
    }

    /** Une zone et une distance, jamais la position d'un équipement. */
    fun dangerZones(o: RouteOutlook): String {
        val next = o.nextDangerZoneM
        if (o.dangerZones == 0 || next == null) return "Aucune zone de danger connue sur le reste du trajet."
        if (next <= 0.0) {
            val after = o.dangerZones - 1
            return "Vous êtes dans une zone de danger. " + when (after) {
                0 -> "C'est la dernière du trajet."
                1 -> "Il en reste 1 autre ensuite."
                else -> "Il en reste $after autres ensuite."
            }
        }
        return if (o.dangerZones == 1) "1 zone de danger sur le reste du trajet, dans ${spokenDistance(next)}."
        else "${o.dangerZones} zones de danger sur le reste du trajet. La prochaine est dans ${spokenDistance(next)}."
    }

    fun summary(remainingM: Double, remainingS: Double, o: RouteOutlook): String {
        val head = remaining(remainingM, remainingS)
        val zones = if (o.dangerZones == 0) "aucune zone de danger" else plural(o.dangerZones, "zone de danger", "zones de danger")
        if (!o.profileKnown) return "$head ${zones.replaceFirstChar { it.uppercase() }}. Péages et limitations inconnus pour cet itinéraire."
        val tolls = if (o.tolls == 0) "Aucun péage" else plural(o.tolls, "péage", "péages")
        val lights = if (o.trafficLights == 0) "aucun carrefour à feux" else plural(o.trafficLights, "carrefour à feux", "carrefours à feux")
        return "$head $tolls, $zones, $lights."
    }

    fun failure() = "Désolé, cette commande n'a pas abouti."
    fun unknown(text: String) = if (text.isBlank()) "Je n'ai rien entendu." else "Je n'ai pas compris « $text ». Dites « aide » pour connaître les commandes."
    fun notFound(query: String) = "Je n'ai pas trouvé « $query »."

    fun arrival(etaMs: Long, remainingS: Double, zone: ZoneId) = "Arrivée prévue à ${spokenClock(etaMs, zone)}, dans ${spokenDuration(remainingS)}."
    fun remaining(distanceM: Double, durationS: Double) = "Il reste ${spokenDistance(distanceM)}, environ ${spokenDuration(durationS)}."
    fun next(distanceM: Double, instruction: String) = "Dans ${spokenDistance(distanceM)} : ${instruction.trimEnd('.')}."
    fun speedLimit(kmh: Int?) = if (kmh == null) "La limitation n'est pas connue ici." else "Limitation à $kmh kilomètres heure."
    fun started(label: String, etaMs: Long, zone: ZoneId) = "C'est parti pour $label. Arrivée prévue à ${spokenClock(etaMs, zone)}."
    fun recalculated(etaMs: Long, zone: ZoneId) = "Itinéraire recalculé. Arrivée prévue à ${spokenClock(etaMs, zone)}."
    fun routeFailed(e: AppError) = when (e) {
        AppError.Network, AppError.Timeout -> "Pas de connexion pour calculer l'itinéraire."
        AppError.PermissionDenied -> "Position inconnue : autorisez la localisation."
        AppError.NoResult -> "Aucun itinéraire trouvé."
        else -> "Le calcul de l'itinéraire a échoué."
    }

    fun nearby(c: PoiCategory) = when (c) {
        PoiCategory.FUEL -> "Voici les stations-service autour de vous."
        PoiCategory.CHARGING -> "Voici les bornes de recharge autour de vous."
        PoiCategory.PARKING -> "Voici les parkings autour de vous."
        PoiCategory.REST_AREA -> "Voici les aires de repos autour de vous."
        PoiCategory.RESTAURANT -> "Voici les restaurants autour de vous."
        PoiCategory.SUPERMARKET -> "Voici les supermarchés autour de vous."
        PoiCategory.BAKERY -> "Voici les boulangeries autour de vous."
        PoiCategory.PHARMACY -> "Voici les pharmacies autour de vous."
        PoiCategory.TOILETS -> "Voici les toilettes autour de vous."
        PoiCategory.ATM -> "Voici les distributeurs de billets autour de vous."
        PoiCategory.HOTEL -> "Voici les hôtels autour de vous."
        PoiCategory.CAR_REPAIR -> "Voici les garages autour de vous."
        PoiCategory.CAR_WASH -> "Voici les stations de lavage autour de vous."
        PoiCategory.HOSPITAL -> "Voici les hôpitaux autour de vous."
        PoiCategory.VIEWPOINT -> "Voici les sites à découvrir."
        PoiCategory.NATURE -> "Voici les sites naturels à proximité."
        PoiCategory.HERITAGE -> "Voici les monuments et châteaux à proximité."
        PoiCategory.VILLAGE -> "Voici les villages à proximité."
        PoiCategory.CAFE -> "Voici les cafés autour de vous."
    }

    /** Tournure neutre : « route fermée » est féminin, « bouchon » masculin. */
    fun reported(k: ReportKind) = "Signalement envoyé : ${kindLabel(k)}. Merci !"
    fun kindLabel(k: ReportKind) = when (k) {
        ReportKind.ACCIDENT -> "accident"
        ReportKind.JAM -> "bouchon"
        ReportKind.OBSTACLE -> "obstacle"
        ReportKind.CLOSED -> "route fermée"
        ReportKind.ROADWORK -> "travaux"
        ReportKind.WEATHER -> "danger météo"
        ReportKind.POTHOLE -> "nid-de-poule"
        ReportKind.WORK_LIGHT -> "feu de chantier"
        ReportKind.HAZARD -> "danger"
    }

    fun optionLabel(o: AvoidOption) = when (o) {
        AvoidOption.TOLLS -> "péages"
        AvoidOption.HIGHWAYS -> "autoroutes"
        AvoidOption.TUNNELS -> "tunnels"
        AvoidOption.FERRIES -> "ferries"
    }

    fun apply(p: RoutePreferences, o: AvoidOption, on: Boolean) = when (o) {
        AvoidOption.TOLLS -> p.copy(avoidTolls = on)
        AvoidOption.HIGHWAYS -> p.copy(avoidHighways = on)
        AvoidOption.TUNNELS -> p.copy(avoidTunnels = on)
        AvoidOption.FERRIES -> p.copy(avoidFerries = on)
    }

    fun avoidAlready(o: AvoidOption, on: Boolean) = if (on) "Les ${optionLabel(o)} sont déjà évités." else "Les ${optionLabel(o)} sont déjà autorisés."

    /** [deltaMin] : écart d'heure d'arrivée après recalcul (minutes), null hors guidage. */
    fun avoidDone(o: AvoidOption, on: Boolean, deltaMin: Long?): String {
        val head = if (on) "J'évite les ${optionLabel(o)}." else "Les ${optionLabel(o)} sont de nouveau autorisés."
        return when {
            deltaMin == null -> "$head Ce sera appliqué à vos prochains itinéraires."
            deltaMin == 0L -> "$head Même heure d'arrivée."
            deltaMin > 0 -> "$head $deltaMin ${if (deltaMin == 1L) "minute" else "minutes"} de plus."
            else -> "$head ${-deltaMin} ${if (deltaMin == -1L) "minute" else "minutes"} de moins."
        }
    }

    fun avoidSavedRouteFailed(o: AvoidOption, on: Boolean) =
        (if (on) "J'évite désormais les ${optionLabel(o)}" else "Les ${optionLabel(o)} sont de nouveau autorisés") + ", mais le recalcul a échoué."

    fun spokenClock(epochMs: Long, zone: ZoneId): String {
        val t = java.time.Instant.ofEpochMilli(epochMs).atZone(zone)
        return if (t.minute == 0) "${t.hour} heures" else "${t.hour} heures ${t.minute}"
    }

    fun spokenDuration(seconds: Double): String {
        val min = (seconds / 60).roundToInt().coerceAtLeast(1)
        if (min < 60) return if (min == 1) "1 minute" else "$min minutes"
        val h = min / 60; val m = min % 60
        val hours = if (h == 1) "1 heure" else "$h heures"
        return if (m == 0) hours else "$hours $m"
    }

    fun spokenDistance(meters: Double): String = when {
        meters < 1000 -> "${((meters / 10).roundToInt() * 10).coerceAtLeast(10)} mètres"
        // « 3,0 km » s'écrit mais ne se dit pas : « 3 kilomètres », et « 1 kilomètre » au singulier.
        meters < 10_000 -> Formatters.distance(meters).replace(",0 km", " km").let { if (it == "1 km") "1 kilomètre" else it.replace(" km", " kilomètres") }
        else -> "${(meters / 1000).roundToInt()} kilomètres"
    }
}
