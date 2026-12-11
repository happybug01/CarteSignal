package com.cartesignal.app.loc

import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager

/**
 * Pousse la position réelle de l'appareil dans le fournisseur GPS de test de l'OS,
 * pour que CarteSignal se comporte comme un GPS aux yeux des autres applications.
 *
 * Sur Android 6+, l'application doit être choisie comme « application de position
 * fictive » dans les options développeur, sinon addTestProvider lève une
 * SecurityException (gérée ici : [init] renvoie false).
 */
class MockGps(context: Context) {

    private val lm = context.applicationContext
        .getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var ready = false

    fun init(): Boolean {
        ready = try {
            lm.addTestProvider(
                LocationManager.GPS_PROVIDER,
                false, false, false, false,
                true, true, true,
                Criteria.POWER_LOW, Criteria.ACCURACY_FINE
            )
            lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
        return ready
    }

    val isReady: Boolean get() = ready

    fun push(source: Location) {
        if (!ready) return
        try {
            val l = Location(source).apply { time = System.currentTimeMillis() }
            lm.setTestProviderLocation(LocationManager.GPS_PROVIDER, l)
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        if (!ready) return
        try {
            lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, false)
            lm.removeTestProvider(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) {
        }
        ready = false
    }
}
