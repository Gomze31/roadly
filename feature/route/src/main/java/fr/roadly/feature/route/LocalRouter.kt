package fr.roadly.feature.route

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import btools.routingapp.IBRouterService
import fr.roadly.core.model.*
import fr.roadly.core.model.ManeuverType.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.UUID
import kotlin.math.abs

/** Service local BRouter, sollicité uniquement après le choix explicite sur la fiche du trajet. */
internal suspend fun localRoute(context: Context, start: GeoPoint, end: GeoPoint): Route? {
    val app = context.applicationContext
    val reply = CompletableDeferred<IBinder?>()
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) { reply.complete(service) }
        override fun onServiceDisconnected(name: ComponentName) { reply.complete(null) }
        override fun onNullBinding(name: ComponentName) { reply.complete(null) }
        override fun onBindingDied(name: ComponentName) { reply.complete(null) }
    }
    val intent = Intent().setClassName("btools.routingapp", "btools.routingapp.BRouterService")
    var bound = false
    return try {
        bound = app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        if (!bound) return null
        val binder = withTimeoutOrNull(5000L) { reply.await() } ?: return null
        val params = Bundle().apply {
            putString("v", "motorcar")
            putString("fast", "1")
            putString("trackFormat", "json")
            putString("turnInstructionFormat", "osmand")
            putString("maxRunningTime", "25")
            putDoubleArray("lats", doubleArrayOf(start.lat, end.lat))
            putDoubleArray("lons", doubleArrayOf(start.lon, end.lon))
        }
        withContext(Dispatchers.IO) {
            val text = IBRouterService.Stub.asInterface(binder).getTrackFromParams(params) ?: return@withContext null
            decodeLocalRoute(text, start, end)
        }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }
    finally { if (bound) app.unbindService(connection) }
}

private val cue = mapOf(
    1 to (CONTINUE to "Continuez tout droit"),
    2 to (TURN_LEFT to "Tournez à gauche"), 3 to (SLIGHT_LEFT to "Obliquez à gauche"),
    4 to (SHARP_LEFT to "Tournez franchement à gauche"),
    5 to (TURN_RIGHT to "Tournez à droite"), 6 to (SLIGHT_RIGHT to "Obliquez à droite"),
    7 to (SHARP_RIGHT to "Tournez franchement à droite"),
    8 to (KEEP_LEFT to "Restez à gauche"), 9 to (KEEP_RIGHT to "Restez à droite"),
    10 to (UTURN_LEFT to "Faites demi-tour"), 11 to (UTURN_RIGHT to "Faites demi-tour"),
    13 to (ROUNDABOUT_ENTER to "Au rond-point"), 14 to (ROUNDABOUT_ENTER to "Au rond-point"),
    15 to (UTURN_LEFT to "Faites demi-tour"), 17 to (EXIT_LEFT to "Sortez à gauche"),
    18 to (EXIT_RIGHT to "Sortez à droite"),
)

internal fun decodeLocalRoute(raw: String, start: GeoPoint, end: GeoPoint): Route? = runCatching {
    require(raw.length in 1..900000)
    val feature = Json.parseToJsonElement(raw).jsonObject.getValue("features").jsonArray.first().jsonObject
    val geo = feature.getValue("geometry").jsonObject
    require(geo.getValue("type").jsonPrimitive.content == "LineString")
    val coords = geo.getValue("coordinates").jsonArray
    require(coords.size in 2..25000)
    val points = coords.map {
        val a = it.jsonArray
        val lat = a[1].jsonPrimitive.double
        val lon = a[0].jsonPrimitive.double
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
        GeoPoint(lat, lon)
    }
    require(points.first().distanceTo(start) <= 60 && points.last().distanceTo(end) <= 100)
    val prop = feature.getValue("properties").jsonObject
    val duration = prop.getValue("total-time").jsonPrimitive.double
    require(duration in 1.0..172800.0)
    val along = DoubleArray(points.size)
    for (i in 1..points.lastIndex) along[i] = along[i-1] + points[i-1].distanceTo(points[i])
    val length = along.last()
    require(length in 30.0..3000000.0 && length / duration < 60)
    val hints = prop["voicehints"]?.jsonArray.orEmpty()
    require(hints.size <= 3000)
    val marks = mutableListOf(Maneuver(DEPART, "Suivez le tracé hors connexion", null, 0.0, 0.0, 0, null))
    for (hint in hints) {
        val a = hint.jsonArray
        val i = a[0].jsonPrimitive.int
        val code = a[1].jsonPrimitive.int
        require(i in points.indices)
        if (i == 0 || i == points.lastIndex) continue
        require(i > marks.last().beginShapeIndex)
        val (type, text) = cue.getValue(code)
        val exit = if (type == ROUNDABOUT_ENTER) abs(a[2].jsonPrimitive.int).takeIf { it in 1..20 } else null
        val label = when {
            exit == null -> text
            exit == 1 -> "$text, prenez la première sortie"
            else -> "$text, prenez la sortie numéro $exit"
        }
        marks += Maneuver(type, label, null, 0.0, 0.0, i, exit)
    }
    marks += Maneuver(ARRIVE, "Vous êtes arrivé", null, 0.0, 0.0, points.lastIndex, null)
    val times = prop["times"]?.jsonArray?.map { it.jsonPrimitive.double }?.takeIf { list ->
        list.size == points.size && list.first() == 0.0 && abs(list.last()-duration) < 2 &&
            list.zipWithNext().all { it.second >= it.first }
    }
    val steps = marks.mapIndexed { i, step ->
        val from = step.beginShapeIndex
        val to = marks.getOrNull(i+1)?.beginShapeIndex ?: from
        val meters = along[to] - along[from]
        step.copy(lengthMeters = meters, durationSeconds = if (times != null) times[to]-times[from] else duration*meters/length)
    }
    Route("local-" + UUID.randomUUID(), RouteCosting.FASTEST, length, duration, points, steps, false, "brouter")
}.getOrNull()
