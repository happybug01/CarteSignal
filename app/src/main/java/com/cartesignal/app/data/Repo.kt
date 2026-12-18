package com.cartesignal.app.data

import android.content.SharedPreferences
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.AppDatabase
import com.cartesignal.app.data.db.BtScanEntity
import com.cartesignal.app.data.db.OfflineMapEntity
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.SessionEntity
import com.cartesignal.app.data.db.SessionMode
import com.cartesignal.app.data.db.Source
import com.cartesignal.app.data.db.TransportEventEntity
import com.cartesignal.app.data.db.WifiScanEntity
import com.cartesignal.app.stats.Stats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

/**
 * Point d'accès unique aux données 100% locales + préférences.
 */
class Repo(
    private val app: SignalMapApp,
    val db: AppDatabase,
    private val prefs: SharedPreferences
) {
    // ---- Flux réactifs ----
    val sessions: Flow<List<SessionEntity>> = db.sessionDao().flowAll()
    val activeSession: Flow<SessionEntity?> = db.sessionDao().flowActive()
    val sessionSamples: Flow<List<SampleEntity>> = db.sampleDao().flowBySource(Source.SESSION)
    val backgroundSamples: Flow<List<SampleEntity>> = db.sampleDao().flowBySource(Source.BACKGROUND)
    val lastSample: Flow<SampleEntity?> = db.sampleDao().flowLast()
    val offlineMaps: Flow<List<OfflineMapEntity>> = db.offlineMapDao().flowAll()
    val activeOfflineMap: Flow<OfflineMapEntity?> =
        offlineMaps.map { list -> list.firstOrNull { it.id == prefs.getLong(KEY_ACTIVE_MAP, -1L) } }

    fun sessionFlow(id: Long) = db.sessionDao().flowById(id)
    fun samplesBySessionFlow(id: Long) = db.sampleDao().flowBySession(id)
    fun sampleFlow(id: Long) = db.sampleDao().flowById(id)
    fun countBySessionFlow(id: Long) = db.sampleDao().flowCountBySession(id)
    fun wifiBySessionFlow(id: Long) = db.wifiDao().flowBySession(id)
    fun wifiCountFlow(id: Long) = db.wifiDao().flowCountBySession(id)
    fun btBySessionFlow(id: Long) = db.btDao().flowBySession(id)
    fun btCountFlow(id: Long) = db.btDao().flowCountBySession(id)
    fun transportEventsBySessionFlow(id: Long) = db.transportEventDao().flowBySession(id)

    // ---- Écritures ----
    suspend fun startSession(
        name: String,
        mode: String = SessionMode.GPS,
        transportLineId: String? = null,
        transportLineName: String? = null,
        operatorFilter: String? = null
    ): Long = db.sessionDao().insert(
        SessionEntity(
            name = name,
            startedAt = System.currentTimeMillis(),
            mode = mode,
            transportLineId = transportLineId,
            transportLineName = transportLineName,
            operatorFilter = operatorFilter
        )
    )

    suspend fun addTransportEvent(e: TransportEventEntity): Long = db.transportEventDao().insert(e)

    /** Finalise une session : calcule km, dBm moyen, répartition des technos, Wi-Fi/BT croisés. */
    suspend fun endSession(id: Long) {
        val samples = db.sampleDao().listBySession(id)
        val stats = Stats.compute(samples, antiJumpEnabled)
        val wifi = db.wifiDao().uniqueCountBySession(id)
        val bt = db.btDao().uniqueCountBySession(id)
        val existing = db.sessionDao().getById(id) ?: return
        db.sessionDao().update(
            existing.copy(
                active = false,
                endedAt = System.currentTimeMillis(),
                distanceMeters = stats.distanceMeters,
                measuredDistanceMeters = stats.measuredDistanceMeters,
                pointCount = stats.pointCount,
                avgDbm = stats.avgDbm,
                techBreakdown = Stats.breakdownToJson(stats.breakdown),
                uniqueWifi = wifi,
                uniqueBt = bt
            )
        )
    }

    suspend fun addSample(s: SampleEntity): Long = db.sampleDao().insert(s)

    suspend fun updateSamplePosition(id: Long, lat: Double, lon: Double) =
        db.sampleDao().updatePosition(id, lat, lon)

    suspend fun listSamplesBySession(id: Long) = db.sampleDao().listBySession(id)

    suspend fun sampleById(id: Long) = db.sampleDao().getByIdSuspend(id)

    suspend fun sampleCount(): Long = db.sampleDao().countAllSuspend()

    /** Supprime un point (ex. fausse position GPS) et recalcule les stats de sa session. */
    suspend fun deleteSample(id: Long) {
        val sample = db.sampleDao().getByIdSuspend(id) ?: return
        db.sampleDao().deleteById(id)
        val sid = sample.sessionId ?: return
        val samples = db.sampleDao().listBySession(sid)
        val stats = Stats.compute(samples, antiJumpEnabled)
        db.sessionDao().getById(sid)?.let { sess ->
            db.sessionDao().update(
                sess.copy(
                    distanceMeters = stats.distanceMeters,
                    measuredDistanceMeters = stats.measuredDistanceMeters,
                    pointCount = stats.pointCount,
                    avgDbm = stats.avgDbm,
                    techBreakdown = Stats.breakdownToJson(stats.breakdown)
                )
            )
        }
    }
    suspend fun addWifi(list: List<WifiScanEntity>) { if (list.isNotEmpty()) db.wifiDao().insertAll(list) }
    suspend fun addBt(list: List<BtScanEntity>) { if (list.isNotEmpty()) db.btDao().insertAll(list) }

    suspend fun deleteSession(id: Long) {
        db.sampleDao().deleteBySession(id)
        db.wifiDao().deleteBySession(id)
        db.btDao().deleteBySession(id)
        db.transportEventDao().deleteBySession(id)
        db.sessionDao().delete(id)
    }

    suspend fun wipeAll() {
        db.sampleDao().deleteAll()
        db.wifiDao().deleteAll()
        db.btDao().deleteAll()
        db.transportEventDao().deleteAll()
        offlineMaps.first().forEach { entity ->
            runCatching { File(entity.filePath).delete() }
            db.offlineMapDao().delete(entity)
        }
        sessions.first().forEach { db.sessionDao().delete(it.id) }
    }

    // ---- Préférences ----
    var bgEnabled: Boolean
        get() = prefs.getBoolean(KEY_BG_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_BG_ENABLED, v).apply()

    var mockGpsEnabled: Boolean
        get() = prefs.getBoolean(KEY_MOCK_GPS, false)
        set(v) = prefs.edit().putBoolean(KEY_MOCK_GPS, v).apply()

    var sessionSampleSeconds: Int
        get() = prefs.getInt(KEY_SESSION_SAMPLE_SEC, 2).coerceIn(1, 30)
        set(v) = prefs.edit().putInt(KEY_SESSION_SAMPLE_SEC, v).apply()

    /** Filtre anti-saut GPS : ignore les déplacements > ~360 km/h (fausses positions). */
    var antiJumpEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANTI_JUMP, true)
        set(v) = prefs.edit().putBoolean(KEY_ANTI_JUMP, v).apply()

    var activeMapId: Long
        get() = prefs.getLong(KEY_ACTIVE_MAP, -1L)
        set(v) = prefs.edit().putLong(KEY_ACTIVE_MAP, v).apply()

    companion object {
        const val KEY_BG_ENABLED = "bg_enabled"
        const val KEY_MOCK_GPS = "mock_gps"
        const val KEY_SESSION_SAMPLE_SEC = "session_sample_sec"
        const val KEY_ACTIVE_MAP = "active_map"
        const val KEY_ANTI_JUMP = "anti_jump"
    }
}
