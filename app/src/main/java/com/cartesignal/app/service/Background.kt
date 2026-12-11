package com.cartesignal.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEventListener
import android.os.BatteryManager
import android.os.SystemClock
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.Repo
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.Source
import com.cartesignal.app.loc.LocationTracker
import com.cartesignal.app.signal.SignalReader
import com.cartesignal.app.stats.Stats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Mode CONTINU : un échantillon GPS + signal toutes les 5 à 60 minutes.
 * L'intervalle s'adapte au mouvement : au repos on espace (jusqu'à 60 min),
 * en déplacement on revient à 5 min. Un capteur de « significant motion »
 * déclenche un échantillon immédiat quand l'utilisateur se remet à bouger.
 */
object BackgroundScheduler {

    const val KEY_INTERVAL_MIN = "bg_interval_min"
    const val KEY_LAST_LAT = "bg_last_lat"
    const val KEY_LAST_LON = "bg_last_lon"
    const val KEY_LAST_TIME = "bg_last_time"
    const val KEY_NEXT_AT = "bg_next_at"

    const val MIN_INTERVAL_MIN = 5
    const val MAX_INTERVAL_MIN = 60
    const val DEFAULT_INTERVAL_MIN = 10

    private var motionListener: TriggerEventListener? = null
    private var motionSensor: Sensor? = null

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(SignalMapApp.PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(Repo.KEY_BG_ENABLED, false)

    fun currentIntervalMin(context: Context): Int =
        prefs(context).getInt(KEY_INTERVAL_MIN, DEFAULT_INTERVAL_MIN)
            .coerceIn(MIN_INTERVAL_MIN, MAX_INTERVAL_MIN)

    fun nextAt(context: Context): Long = prefs(context).getLong(KEY_NEXT_AT, 0L)
    fun lastSampleAt(context: Context): Long = prefs(context).getLong(KEY_LAST_TIME, 0L)

    fun enable(context: Context) {
        prefs(context).edit()
            .putBoolean(Repo.KEY_BG_ENABLED, true)
            .putInt(KEY_INTERVAL_MIN, DEFAULT_INTERVAL_MIN)
            .apply()
        registerMotion(context)
        schedule(context, 1)
    }

    fun disable(context: Context) {
        prefs(context).edit().putBoolean(Repo.KEY_BG_ENABLED, false).apply()
        cancelAlarm(context)
        unregisterMotion(context)
    }

    fun schedule(context: Context, delayMin: Long) {
        val p = prefs(context)
        if (!p.getBoolean(Repo.KEY_BG_ENABLED, false)) return
        val delayMs = if (delayMin <= 0) 20_000 else delayMin * 60_000
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context)
        am.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delayMs,
            pi
        )
        p.edit().putLong(KEY_NEXT_AT, System.currentTimeMillis() + delayMs).apply()
    }

    private fun cancelAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(alarmPendingIntent(context))
        prefs(context).edit().remove(KEY_NEXT_AT).apply()
    }

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, BackgroundAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Ajuste l'intervalle selon le déplacement constaté depuis le dernier échantillon. */
    fun adaptInterval(p: SharedPreferences, distMeters: Double): Int {
        val cur = p.getInt(KEY_INTERVAL_MIN, DEFAULT_INTERVAL_MIN).coerceIn(MIN_INTERVAL_MIN, MAX_INTERVAL_MIN)
        val next = when {
            distMeters < 25 -> (cur * 2).coerceAtMost(MAX_INTERVAL_MIN) // au repos : on espace
            distMeters > 150 -> MIN_INTERVAL_MIN                        // en mouvement : 5 min
            else -> cur.coerceIn(MIN_INTERVAL_MIN, 30)
        }
        p.edit().putInt(KEY_INTERVAL_MIN, next).apply()
        return next
    }

    fun registerMotion(context: Context) {
        if (motionListener != null) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) ?: return
        val listener = object : TriggerEventListener() {
            override fun onTrigger(event: android.hardware.TriggerEvent?) {
                val p = prefs(context)
                if (p.getBoolean(Repo.KEY_BG_ENABLED, false)) {
                    val last = p.getLong(KEY_LAST_TIME, 0L)
                    if (System.currentTimeMillis() - last > 180_000) {
                        val app = context.applicationContext as SignalMapApp
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                            try {
                                sampleOnce(app)
                            } catch (_: Exception) {
                            }
                            schedule(context, currentIntervalMin(context).toLong())
                        }
                    }
                }
                // réarme le capteur (one-shot)
                try {
                    sm.requestTriggerSensor(this, sensor)
                } catch (_: Exception) {
                }
            }
        }
        motionListener = listener
        motionSensor = sensor
        try {
            sm.requestTriggerSensor(listener, sensor)
        } catch (_: Exception) {
        }
    }

    fun unregisterMotion(context: Context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        motionListener?.let { l ->
            val s = motionSensor
            if (s != null) {
                try {
                    sm.cancelTriggerSensor(l, s)
                } catch (_: Exception) {
                }
            }
        }
        motionListener = null
        motionSensor = null
    }

    /** Enregistre un échantillon de fond + met à jour l'intervalle adaptatif. */
    suspend fun sampleOnce(app: SignalMapApp) {
        val p = app.prefs
        val tracker = LocationTracker(app)
        val loc = tracker.awaitFix(20_000) ?: return
        val sig = SignalReader(app).current()

        val hasLast = p.contains(KEY_LAST_LAT)
        val dist = if (hasLast) Stats.haversineMeters(
            Double.fromBits(p.getLong(KEY_LAST_LAT, 0L)),
            Double.fromBits(p.getLong(KEY_LAST_LON, 0L)),
            loc.latitude, loc.longitude
        ) else 999.0
        adaptInterval(p, dist)

        p.edit()
            .putLong(KEY_LAST_LAT, loc.latitude.toRawBits())
            .putLong(KEY_LAST_LON, loc.longitude.toRawBits())
            .putLong(KEY_LAST_TIME, System.currentTimeMillis())
            .apply()

        val battery = contextBattery(app)
        app.repo.addSample(
            SampleEntity(
                timestamp = System.currentTimeMillis(),
                lat = loc.latitude,
                lon = loc.longitude,
                accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
                source = Source.BACKGROUND,
                sessionId = null,
                tech = sig.tech,
                bars = sig.bars,
                dbm = sig.dbm,
                rsrq = sig.rsrq,
                snr = sig.snr,
                operator = sig.operator,
                mccMnc = sig.mccMnc,
                cellId = sig.cellId,
                tac = sig.tac,
                roaming = sig.roaming,
                speedKmh = if (loc.hasSpeed()) loc.speed * 3.6f else null,
                batteryLevel = battery?.first,
                batteryCharging = battery?.second
            )
        )
    }

    private fun contextBattery(context: Context): Pair<Int?, Boolean?> {
        return try {
            val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val charging = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
            Pair(if (level >= 0 && scale > 0) level * 100 / scale else null, charging)
        } catch (_: Exception) {
            Pair(null, null)
        }
    }
}

class BackgroundAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SignalMapApp
        if (!BackgroundScheduler.isEnabled(context)) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                BackgroundScheduler.sampleOnce(app)
            } catch (_: Exception) {
            } finally {
                BackgroundScheduler.schedule(context, BackgroundScheduler.currentIntervalMin(context).toLong())
                pending.finish()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!BackgroundScheduler.isEnabled(context)) return
        BackgroundScheduler.registerMotion(context)
        BackgroundScheduler.schedule(context, 2)
    }
}
