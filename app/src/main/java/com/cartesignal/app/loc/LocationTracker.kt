package com.cartesignal.app.loc

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Localisation 100% locale via le LocationManager système (GPS + réseau),
 * aucune dépendance à Google Play Services → fonctionne hors connexion.
 */
class LocationTracker(context: Context) {

    private val appContext = context.applicationContext
    private val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null

    fun lastKnown(): Location? = try {
        listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { p ->
            try {
                lm.getLastKnownLocation(p)
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }
    } catch (_: Exception) {
        null
    }

    /** Démarre des mises à jour continues. [onLocation] est appelé sur le thread principal. */
    @SuppressLint("MissingPermission")
    fun start(minIntervalMs: Long, minDistanceM: Float, onLocation: (Location) -> Unit) {
        stop()
        val l = LocationListener { loc -> onLocation(loc) }
        listener = l
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            .ifEmpty { listOf(LocationManager.GPS_PROVIDER) }
        for (p in providers) {
            try {
                lm.requestLocationUpdates(p, minIntervalMs, minDistanceM, l, Looper.getMainLooper())
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        listener?.let {
            try {
                lm.removeUpdates(it)
            } catch (_: Exception) {
            }
        }
        listener = null
    }

    /** Attend un fix GPS/réseau unique (avec timeout). Retourne aussi le dernier fix connu si dispo. */
    @SuppressLint("MissingPermission")
    suspend fun awaitFix(timeoutMs: Long = 20_000): Location? = withContext(Dispatchers.Main) {
        lastKnown()?.let { return@withContext it }
        val deferred = CompletableDeferred<Location>()
        val l = LocationListener { loc -> if (!deferred.isCompleted) deferred.complete(loc) }
        try {
            lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, l, Looper.getMainLooper())
            lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, l, Looper.getMainLooper())
        } catch (_: Exception) {
        }
        try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (_: Exception) {
            null
        } finally {
            try {
                lm.removeUpdates(l)
            } catch (_: Exception) {
            }
        }
    }
}
