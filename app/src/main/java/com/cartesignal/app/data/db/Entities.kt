package com.cartesignal.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Source d'un échantillon de signal. */
object Source {
    const val SESSION = "SESSION"       // session manuelle (trajet continu)
    const val BACKGROUND = "BACKGROUND" // collecte en continu espacée
}

/** Mode de localisation d'une session. */
object SessionMode {
    const val GPS = "GPS"           // GPS classique
    const val TRANSPORT = "TRANSPORT" // métro/RER manuel : l'utilisateur indique les stations
    const val TRANSPORT_AUTO = "TRANSPORT_AUTO" // métro/RER auto : détection des stations via les fix GPS
}

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val active: Boolean = true,
    val distanceMeters: Double = 0.0,
    val pointCount: Int = 0,
    val avgDbm: Int? = null,
    /** JSON compact : {"5G":12,"4G":40,...} */
    val techBreakdown: String = "{}",
    /** Distance ne comptant que les points avec info réseau + localisation crédible. */
    val measuredDistanceMeters: Double = 0.0,
    val uniqueWifi: Int = 0,
    val uniqueBt: Int = 0,
    /** GPS ou TRANSPORT */
    val mode: String = SessionMode.GPS,
    /** Ligne choisie en mode TRANSPORT (id interne, ex. C01742) */
    val transportLineId: String? = null,
    /** Nom affichable de la ligne (ex. « M1 », « RER A ») */
    val transportLineName: String? = null,
    /** Opérateur suivi pour cette session (détecté auto, modifiable) — null = tous */
    val operatorFilter: String? = null
)

/** Événement « arrivée / départ en station » pendant une session en mode TRANSPORT. */
@Entity(tableName = "transport_events", indices = [Index("sessionId"), Index("timestamp")])
data class TransportEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestamp: Long,
    /** index de la station dans la ligne (ordre du tracé) */
    val stationIndex: Int,
    val stationName: String,
    val lat: Double,
    val lon: Double,
    /** ARRIVE ou DEPART */
    val kind: String
)

@Entity(
    tableName = "samples",
    indices = [Index("sessionId"), Index("source"), Index("timestamp")]
)
data class SampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val lat: Double,
    val lon: Double,
    val accuracy: Float? = null,
    val source: String,
    val sessionId: Long? = null,
    val tech: String = "AUCUN",
    val bars: Int = 0,
    val dbm: Int? = null,
    val rsrq: Int? = null,
    val snr: Int? = null,
    val operator: String? = null,
    val mccMnc: String? = null,
    val cellId: Long? = null,
    val tac: Int? = null,
    val roaming: Boolean = false,
    val speedKmh: Float? = null,
    val batteryLevel: Int? = null,
    val batteryCharging: Boolean? = null
)

@Entity(tableName = "wifi_scans", indices = [Index("sessionId")])
data class WifiScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val sessionId: Long? = null,
    val ssid: String,
    val bssid: String,
    val frequencyMhz: Int = 0,
    val levelDbm: Int = 0,
    val capabilities: String = ""
)

@Entity(tableName = "bt_scans", indices = [Index("sessionId")])
data class BtScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val sessionId: Long? = null,
    val name: String?,
    val address: String,
    val rssi: Int = 0,
    val deviceType: String = ""
)

@Entity(tableName = "offline_maps")
data class OfflineMapEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val filePath: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusKm: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val tileCount: Int = 0,
    val sizeBytes: Long = 0,
    val createdAt: Long = 0
)
