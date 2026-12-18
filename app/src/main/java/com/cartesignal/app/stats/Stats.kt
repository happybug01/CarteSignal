package com.cartesignal.app.stats

import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.signal.Tech
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Calculs de statistiques : distances, signaux, durées, agrégats par technologie. */
object Stats {

    private const val EARTH_R = 6371000.0

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).let { it * it }
        return 2 * EARTH_R * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Vitesse max crédible (m/s) ≈ 360 km/h : au-delà, c'est un saut GPS aberrant. */
    private const val MAX_PLAUSIBLE_SPEED_MPS = 100.0
    /** Précision GPS max crédible pour qu'un point compte comme « mesuré ». */
    private const val MAX_PLAUSIBLE_ACCURACY_M = 100f

    /** Un échantillon est « mesuré » s'il a une vraie info réseau ET une position GPS crédible. */
    fun isMeasuredSample(s: SampleEntity): Boolean =
        s.tech != Tech.NONE && s.tech != "UNKNOWN" && s.tech.isNotBlank() &&
            (s.accuracy == null || s.accuracy <= MAX_PLAUSIBLE_ACCURACY_M)

    /**
     * Distance parcourue sur une liste d'échantillons ordonnés dans le temps.
     * @param antiJump si true, ignore les segments dont la vitesse implicite dépasse
     *        ~360 km/h (sauts GPS aberrants, ex. fausse position à l'étranger).
     * @param onlyMeasured si true, ne compte que les segments entre échantillons « mesurés »
     *        (info réseau + localisation crédible).
     */
    fun distanceOf(samples: List<SampleEntity>, antiJump: Boolean = false, onlyMeasured: Boolean = false): Double {
        var total = 0.0
        var last: SampleEntity? = null
        for (s in samples) {
            if (onlyMeasured && !isMeasuredSample(s)) continue
            val l = last
            if (l == null) { last = s; continue }
            val d = haversineMeters(l.lat, l.lon, s.lat, s.lon)
            val dtSec = ((s.timestamp - l.timestamp) / 1000.0).coerceAtLeast(0.001)
            val jump = antiJump && d / dtSec > MAX_PLAUSIBLE_SPEED_MPS
            if (!jump) { total += d; last = s }
            // si saut rejeté : on garde le dernier point accepted, le point aberrant est ignoré
        }
        return total
    }

    fun avgDbm(samples: List<SampleEntity>): Int? {
        val vals = samples.mapNotNull { it.dbm }
        return if (vals.isEmpty()) null else vals.average().toInt()
    }

    fun techBreakdown(samples: List<SampleEntity>): Map<String, Int> {
        val map = linkedMapOf<String, Int>()
        for (t in Tech.order) map[t] = 0
        for (s in samples) map[s.tech] = (map[s.tech] ?: 0) + 1
        return map.filterValues { it > 0 }
    }

    fun breakdownToJson(map: Map<String, Int>): String =
        map.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" }

    fun breakdownFromJson(json: String): Map<String, Int> {
        if (json.length < 3) return emptyMap()
        return json.removePrefix("{").removeSuffix("}")
            .split(",")
            .mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2) {
                    parts[0].trim().trim('"') to (parts[1].trim().toIntOrNull() ?: 0)
                } else null
            }
            .toMap()
    }

    data class SessionStats(
        val distanceMeters: Double,
        /** Distance ne comptant que les points avec info réseau + localisation crédible. */
        val measuredDistanceMeters: Double = 0.0,
        val pointCount: Int,
        val avgDbm: Int?,
        val breakdown: Map<String, Int>,
        val dominantTech: String,
        val avgSpeedKmh: Double? = null,
        val maxSpeedKmh: Double? = null
    )

    fun compute(samples: List<SampleEntity>, antiJump: Boolean = false): SessionStats {
        val breakdown = techBreakdown(samples)
        val dominant = breakdown.maxByOrNull { it.value }?.key ?: Tech.NONE
        val speeds = samples.mapNotNull { it.speedKmh }
        return SessionStats(
            distanceMeters = distanceOf(samples, antiJump),
            measuredDistanceMeters = distanceOf(samples, antiJump, onlyMeasured = true),
            pointCount = samples.size,
            avgDbm = avgDbm(samples),
            breakdown = breakdown,
            dominantTech = dominant,
            avgSpeedKmh = speeds.takeIf { it.isNotEmpty() }?.average()?.toDouble(),
            maxSpeedKmh = speeds.takeIf { it.isNotEmpty() }?.maxOrNull()?.toDouble()
        )
    }

    fun formatSpeed(kmh: Double?): String = if (kmh == null) "—" else String.format(Locale.FRANCE, "%.0f km/h", kmh)

    fun formatDistance(meters: Double): String = when {
        meters >= 1000 -> String.format(Locale.FRANCE, "%.1f km", meters / 1000.0)
        else -> String.format(Locale.FRANCE, "%d m", meters.toInt())
    }

    fun formatDuration(ms: Long): String {
        val totalMin = (ms / 60000).coerceAtLeast(0)
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) String.format(Locale.FRANCE, "%d h %02d min", h, m)
        else String.format(Locale.FRANCE, "%d min", m)
    }

    fun formatElapsed(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.FRANCE, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.FRANCE, "%d:%02d", m, sec)
    }
}
