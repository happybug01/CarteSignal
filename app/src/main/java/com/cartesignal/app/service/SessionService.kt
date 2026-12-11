package com.cartesignal.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cartesignal.app.R
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.SessionMode
import com.cartesignal.app.data.db.Source
import com.cartesignal.app.transport.TransportData
import com.cartesignal.app.loc.LocationTracker
import com.cartesignal.app.loc.MockGps
import com.cartesignal.app.scan.Scanners
import com.cartesignal.app.signal.SignalReader
import com.cartesignal.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mode SESSION : suivi continu en service de premier plan.
 * - position GPS lue en continu (1 s / 1 m),
 * - échantillon de signal toutes les N secondes (ou si déplacement / changement de cellule),
 * - scan Wi-Fi toutes les 30 s, scan Bluetooth toutes les 60 s,
 * - si activé, la position est poussée dans le fournisseur GPS fictif de l'OS.
 *
 * Démarré et arrêté manuellement par l'utilisateur.
 */
class SessionService : Service() {

    private val app by lazy { application as SignalMapApp }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var tracker: LocationTracker? = null
    private var mockGps: MockGps? = null
    private var signalReader: SignalReader? = null

    private var sessionId = -1L
    private var sessionName = ""
    private var sessionMode = SessionMode.GPS
    private var transportLine: TransportData.Line? = null
    private val transportEvents = java.util.concurrent.CopyOnWriteArrayList<com.cartesignal.app.data.db.TransportEventEntity>()
    /** Détection auto (TRANSPORT_AUTO) : dernière station détectée via GPS. */
    private var lastAutoStation: Int = -1
    private var lastLat = Double.NaN
    private var lastLon = Double.NaN
    private var lastSampleAt = 0L
    private var lastTech = ""
    private var lastBars = -1
    private var lastLocation: android.location.Location? = null
    private var lastWifiScan = 0L
    private var lastBtScan = 0L
    private var batteryLevel: Int? = null
    private var batteryCharging: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { defaultName() }
                val mode = intent.getStringExtra(EXTRA_MODE) ?: SessionMode.GPS
                val lineId = intent.getStringExtra(EXTRA_LINE_ID)
                val lineName = intent.getStringExtra(EXTRA_LINE_NAME)
                val operator = intent.getStringExtra(EXTRA_OPERATOR)
                startTracking(name, mode, lineId, lineName, operator)
            }
            ACTION_STOP -> stopTracking()
        }
        return START_NOT_STICKY
    }

    private fun startTracking(name: String, mode: String = SessionMode.GPS, lineId: String? = null, lineName: String? = null, operatorFilter: String? = null) {
        if (sessionId > 0) return
        sessionName = name
        sessionMode = mode
        sessionId = runBlocking(Dispatchers.IO) {
            app.repo.startSession(name, mode, lineId, lineName, operatorFilter)
        }
        app.prefs.edit().putLong(KEY_RUNNING_SESSION, sessionId).apply()
        if (mode == SessionMode.TRANSPORT || mode == SessionMode.TRANSPORT_AUTO) {
            transportLine = TransportData.lineById(this, lineId)
            lastAutoStation = -1
            transportEvents.clear()
            scope.launch {
                app.repo.transportEventsBySessionFlow(sessionId).collect { evs ->
                    val changed = evs.size != transportEvents.size
                    transportEvents.clear(); transportEvents.addAll(evs)
                    if (changed) backfillSamplePositions()
                }
            }
        }

        startForegroundWithNotification()

        signalReader = SignalReader(this)
        tracker = LocationTracker(this)
        @SuppressLint("MissingPermission")
        tracker!!.start(1000L, 1f) { loc ->
            lastLocation = loc
            mockGps?.push(loc)
            if (sessionMode == SessionMode.TRANSPORT_AUTO) autoDetectStation(loc)
        }

        if (app.repo.mockGpsEnabled) {
            mockGps = MockGps(this)
            mockGps!!.init()
        }

        thread = HandlerThread("session-sampler").also { it.start() }
        handler = Handler(thread!!.looper)
        handler!!.postDelayed(sampler, 1000)
    }

    private val sampler = object : Runnable {
        override fun run() {
            try {
                sampleOnce()
            } catch (_: Exception) {
            }
            handler?.postDelayed(this, 1000)
        }
    }

    /**
     * Mode TRANSPORT_AUTO : quand un fix GPS frais arrive près d'une station de la ligne
     * (typiquement quand le métro/RER entre en gare aérienne), on enregistre automatiquement
     * les événements arrivée/départ — les mêmes calculs d'interpolation s'appliquent ensuite.
     */
    private fun autoDetectStation(loc: android.location.Location) {
        val line = transportLine ?: return
        if (sessionId <= 0) return
        val now = System.currentTimeMillis()
        if (now - loc.time > 20_000) return // fix pas assez frais
        var bestIdx = -1
        var bestDist = Double.MAX_VALUE
        for ((idx, st) in line.stations.withIndex()) {
            val d = com.cartesignal.app.stats.Stats.haversineMeters(loc.latitude, loc.longitude, st.lat, st.lon)
            if (d < bestDist) { bestDist = d; bestIdx = idx }
        }
        if (bestIdx >= 0 && bestDist <= ARRIVE_RADIUS_M) {
            if (bestIdx != lastAutoStation) {
                val prev = lastAutoStation
                lastAutoStation = bestIdx
                scope.launch {
                    if (prev >= 0) insertAutoEvent(prev, "DEPART", now - 1000)
                    insertAutoEvent(bestIdx, "ARRIVE", now)
                }
            }
        } else if (lastAutoStation >= 0 && bestDist > DEPART_RADIUS_M) {
            val prev = lastAutoStation
            lastAutoStation = -1
            scope.launch { insertAutoEvent(prev, "DEPART", now) }
        }
    }

    private suspend fun insertAutoEvent(stationIdx: Int, kind: String, ts: Long) {
        val line = transportLine ?: return
        val st = line.stations.getOrNull(stationIdx) ?: return
        app.repo.addTransportEvent(
            com.cartesignal.app.data.db.TransportEventEntity(
                sessionId = sessionId,
                timestamp = ts,
                stationIndex = stationIdx,
                stationName = st.name,
                lat = st.lat,
                lon = st.lon,
                kind = kind
            )
        )
    }

    /**
     * Mode TRANSPORT : recalcule la position interpolée de tous les échantillons
     * de la session dès qu'un nouvel événement station est ajouté — le tracé
     * du tronçon précédent apparaît ainsi sur la carte (distance × temps entre stations).
     */
    private fun backfillSamplePositions() {
        val line = transportLine ?: return
        val id = sessionId
        if (id <= 0) return
        scope.launch {
            val evs = transportEvents.toList()
            if (evs.isEmpty()) return@launch
            val samples = app.repo.listSamplesBySession(id)
            for (s in samples) {
                val pos = TransportData.positionAt(line, evs, s.timestamp) ?: continue
                if (pos.first != s.lat || pos.second != s.lon) {
                    app.repo.updateSamplePosition(s.id, pos.first, pos.second)
                }
            }
        }
    }

    private fun sampleOnce() {
        val sig = signalReader?.current() ?: return
        readBattery()
        val now = System.currentTimeMillis()
        val sampleEveryMs = app.repo.sessionSampleSeconds * 1000L

        // Position : GPS si disponible (et en mode GPS), sinon interpolation entre stations en mode TRANSPORT.
        // En mode TRANSPORT, un fix GPS récent (< 20 s) sert d'ancre (ex. quai aérien) ; sinon on interpole.
        val freshLoc = lastLocation?.let { l -> if (now - l.time <= 20_000) l else null }
        var lat: Double
        var lon: Double
        var accuracy: Float? = null
        var speedKmh: Float? = null
        if (sessionMode == SessionMode.TRANSPORT || sessionMode == SessionMode.TRANSPORT_AUTO) {
            val line = transportLine
            if (line != null) {
                val pos = freshLoc?.let { it.latitude to it.longitude }
                    ?: TransportData.positionAt(line, transportEvents.toList(), now)
                if (pos == null) return // pas encore de station indiquée
                lat = pos.first; lon = pos.second
                accuracy = freshLoc?.let { if (it.hasAccuracy()) it.accuracy else null }
                speedKmh = freshLoc?.let { if (it.hasSpeed()) it.speed * 3.6f else null }
            } else return
        } else {
            val loc = tracker?.lastKnown() ?: lastLocation ?: return
            lat = loc.latitude; lon = loc.longitude
            accuracy = if (loc.hasAccuracy()) loc.accuracy else null
            speedKmh = if (loc.hasSpeed()) loc.speed * 3.6f else null
        }

        val dist = if (lastLat.isNaN()) Double.MAX_VALUE
        else com.cartesignal.app.stats.Stats.haversineMeters(lastLat, lastLon, lat, lon)
        val moved = dist >= 2.0
        val due = now - lastSampleAt >= sampleEveryMs
        val changed = sig.tech != lastTech || sig.bars != lastBars

        if (moved || due || changed) {
            val sample = SampleEntity(
                timestamp = now,
                lat = lat,
                lon = lon,
                accuracy = accuracy,
                source = Source.SESSION,
                sessionId = sessionId,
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
                speedKmh = speedKmh,
                batteryLevel = batteryLevel,
                batteryCharging = batteryCharging
            )
            scope.launch { app.repo.addSample(sample) }
            lastLat = lat
            lastLon = lon
            lastSampleAt = now
            lastTech = sig.tech
            lastBars = sig.bars
            updateNotification()
        }

        if (now - lastWifiScan >= 30_000) {
            lastWifiScan = now
            scope.launch { app.repo.addWifi(Scanners.scanWifi(this@SessionService, sessionId)) }
        }
        if (now - lastBtScan >= 60_000) {
            lastBtScan = now
            scope.launch { app.repo.addBt(Scanners.scanBluetooth(this@SessionService, sessionId)) }
        }
    }

    private fun readBattery() {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        batteryLevel = if (level >= 0 && scale > 0) level * 100 / scale else null
        batteryCharging = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
    }

    private fun startForegroundWithNotification() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
    }

    private fun buildNotification(): Notification {
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, SessionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, SignalMapApp.CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(getString(R.string.notif_session_title, sessionName))
            .setContentText(getString(R.string.channel_session_desc))
            .setContentIntent(openPi)
            .addAction(0, getString(R.string.notif_session_stop), stopPi)
            .setOngoing(true)
            .setUsesChronometer(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm?.notify(NOTIF_ID, buildNotification())
    }

    private fun stopTracking() {
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        tracker?.stop()
        mockGps?.shutdown()
        val id = sessionId
        if (id > 0) {
            runBlocking(Dispatchers.IO) { app.repo.endSession(id) }
        }
        app.prefs.edit().remove(KEY_RUNNING_SESSION).apply()
        sessionId = -1
        sessionMode = SessionMode.GPS
        transportLine = null
        transportEvents.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        tracker?.stop()
        mockGps?.shutdown()
        scope.launch { } // scope sera annulé ; la session est finalisée via stopTracking ou au redémarrage
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.cartesignal.app.action.START_SESSION"
        const val ACTION_STOP = "com.cartesignal.app.action.STOP_SESSION"
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_LINE_ID = "extra_line_id"
        const val EXTRA_LINE_NAME = "extra_line_name"
        const val EXTRA_OPERATOR = "extra_operator"
        const val NOTIF_ID = 4101
        /** Rayon de détection d'une station en mode auto (m). */
        const val ARRIVE_RADIUS_M = 80.0
        /** Au-delà, on considère qu'on a quitté la station (m). */
        const val DEPART_RADIUS_M = 150.0
        const val KEY_RUNNING_SESSION = "running_session_id"

        fun start(
            context: Context,
            name: String,
            mode: String = SessionMode.GPS,
            lineId: String? = null,
            lineName: String? = null,
            operatorFilter: String? = null
        ) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, SessionService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_NAME, name)
                    .putExtra(EXTRA_MODE, mode)
                    .putExtra(EXTRA_LINE_ID, lineId)
                    .putExtra(EXTRA_LINE_NAME, lineName)
                    .putExtra(EXTRA_OPERATOR, operatorFilter)
            )
        }

        /** Enregistre un événement arrivée/départ en station pour la session en cours. */
        fun reportStationEvent(context: Context, sessionId: Long, e: com.cartesignal.app.data.db.TransportEventEntity) {
            val app = context.applicationContext as SignalMapApp
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                app.repo.addTransportEvent(e)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, SessionService::class.java).setAction(ACTION_STOP))
        }

        fun isRunning(context: Context): Boolean {
            val prefSet = context.getSharedPreferences(SignalMapApp.PREFS_NAME, Context.MODE_PRIVATE)
                .contains(KEY_RUNNING_SESSION)
            if (!prefSet) return false
            // le pref peut être resté après un kill du process : on vérifie que le service tourne vraiment
            return isServiceAlive(context)
        }

        @Suppress("DEPRECATION")
        private fun isServiceAlive(context: Context): Boolean = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.getRunningServices(Int.MAX_VALUE).any {
                it.service.className == SessionService::class.java.name && it.started
            }
        } catch (_: Exception) {
            true // en cas de doute, on considère que ça tourne
        }

        fun defaultName(): String =
            "Session du " + SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date())
    }
}
