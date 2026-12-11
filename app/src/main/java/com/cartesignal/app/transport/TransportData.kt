package com.cartesignal.app.transport

import android.content.Context
import com.cartesignal.app.data.db.TransportEventEntity
import com.cartesignal.app.stats.Stats
import org.json.JSONObject

/**
 * Données des transports en commun d'Île-de-France (métro, RER, Transilien),
 * embarquées dans l'asset idf_transport.json → 100 % hors ligne.
 *
 * Fournit aussi l'interpolation de position entre deux stations :
 * connaissant les heures d'arrivée/départ, la position à un instant t est
 * interpolée linéairement (en distance) le long du segment entre les deux stations.
 */
object TransportData {

    data class Station(
        val name: String,
        val lat: Double,
        val lon: Double,
        /** distance le long du tracé (m) — ordre d'affichage */
        val s: Double,
        /** index de la polyligne du tracé */
        val poly: Int
    )

    data class Line(
        val id: String,
        val name: String,       // « M1 », « RER A »…
        val color: Int,       // couleur officielle
        val type: String,     // METRO ou RER
        /** tracés simplifiés : liste de polylignes [ [lon, lat], … ] */
        val shapes: List<List<Pair<Double, Double>>>,
        val stations: List<Station>
    )

    @Volatile
    private var cache: List<Line>? = null

    fun load(context: Context): List<Line> {
        cache?.let { return it }
        val json = context.assets.open("idf_transport.json").use {
            it.readBytes().toString(Charsets.UTF_8)
        }
        val root = JSONObject(json)
        val arr = root.getJSONArray("lines")
        val lines = ArrayList<Line>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val shapes = ArrayList<List<Pair<Double, Double>>>()
            val shapesArr = o.getJSONArray("shapes")
            for (p in 0 until shapesArr.length()) {
                val poly = shapesArr.getJSONArray(p)
                val pts = ArrayList<Pair<Double, Double>>(poly.length())
                for (k in 0 until poly.length()) {
                    val c = poly.getJSONArray(k)
                    pts.add(c.getDouble(0) to c.getDouble(1))
                }
                shapes.add(pts)
            }
            val stArr = o.getJSONArray("stations")
            val stations = ArrayList<Station>(stArr.length())
            for (k in 0 until stArr.length()) {
                val s = stArr.getJSONObject(k)
                stations.add(
                    Station(
                        name = s.getString("n"),
                        lat = s.getDouble("la"),
                        lon = s.getDouble("lo"),
                        s = s.optDouble("s", 0.0),
                        poly = s.optInt("p", 0)
                    )
                )
            }
            val colorHex = o.optString("color", "888888").removePrefix("#")
            val color = ("FF" + colorHex).toLong(16).toInt()
            lines.add(
                Line(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    color = color,
                    type = o.optString("type", "METRO"),
                    shapes = shapes,
                    stations = stations
                )
            )
        }
        // métro d'abord, puis RER/Transilien, tri alphabétique
        lines.sortWith(
            compareBy({ if (it.type == "METRO") 0 else 1 }, { it.name.length }, { it.name })
        )
        cache = lines
        return lines
    }

    fun lineById(context: Context, id: String?): Line? =
        id?.let { lid -> load(context).firstOrNull { it.id == lid } }

    /**
     * Position interpolée à l'instant [t] (ms) entre les événements de stations.
     * - avant le 1er événement : position de la 1ère station (ou null si aucun)
     * - entre deux événements A→B : lerp linéaire en distance le long du segment A→B,
     *   proportionnel au temps écoulé
     * - après le dernier : position de la dernière station
     */
    fun positionAt(line: Line, events: List<TransportEventEntity>, t: Long): Pair<Double, Double>? {
        if (events.isEmpty()) return null
        val evs = events.sortedBy { it.timestamp }
        if (t <= evs.first().timestamp) {
            val st = evs.first().let { stationOf(line, it) } ?: return null
            return st.lat to st.lon
        }
        if (t >= evs.last().timestamp) {
            val st = stationOf(line, evs.last()) ?: return null
            return st.lat to st.lon
        }
        for (i in 1 until evs.size) {
            val a = evs[i - 1]
            val b = evs[i]
            if (t >= a.timestamp && t <= b.timestamp) {
                val sa = stationOf(line, a) ?: return null
                val sb = stationOf(line, b) ?: return null
                val span = (b.timestamp - a.timestamp).coerceAtLeast(1L)
                val f = ((t - a.timestamp).toDouble() / span).coerceIn(0.0, 1.0)
                val lat = sa.lat + (sb.lat - sa.lat) * f
                val lon = sa.lon + (sb.lon - sa.lon) * f
                return lat to lon
            }
        }
        val last = evs.last()
        val st = stationOf(line, last) ?: return null
        return st.lat to st.lon
    }

    private fun stationOf(line: Line, e: TransportEventEntity): Station? =
        line.stations.getOrNull(e.stationIndex)

    /** Distance totale du trajet interpolé entre deux stations (m), via les segments de la ligne. */
    fun segmentDistance(line: Line, indexA: Int, indexB: Int): Double {
        val a = indexA.coerceIn(0, line.stations.lastIndex)
        val b = indexB.coerceIn(0, line.stations.lastIndex)
        if (a == b) return 0.0
        val (lo, hi) = if (a < b) a to b else b to a
        var total = 0.0
        for (i in lo until hi) {
            val s1 = line.stations[i]; val s2 = line.stations[i + 1]
            total += Stats.haversineMeters(s1.lat, s1.lon, s2.lat, s2.lon)
        }
        return total
    }
}
