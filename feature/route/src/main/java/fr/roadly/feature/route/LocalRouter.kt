package fr.roadly.feature.route

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import btools.routingapp.IBRouterService
import fr.roadly.core.model.*
import fr.roadly.core.map.decodeLocalRoute
import kotlinx.coroutines.*

/** Service local BRouter, sollicité uniquement après le choix explicite sur la fiche du trajet. */
internal suspend fun localRoute(context: Context, start: GeoPoint, end: GeoPoint): Route? {
    val app = context.applicationContext
    fr.roadly.core.map.RoadNetwork.route(app, start, end)?.let { return it }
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
