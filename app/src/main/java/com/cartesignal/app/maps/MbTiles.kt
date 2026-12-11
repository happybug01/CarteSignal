package com.cartesignal.app.maps

import android.database.sqlite.SQLiteDatabase
import java.io.File
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/** Création de fichiers MBTiles (standard ouvert, lisible hors ligne par osmdroid). */
object MbTiles {

    fun create(file: File, name: String, bounds: String, minZoom: Int, maxZoom: Int) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
        db.execSQL(
            "CREATE TABLE tiles (" +
                "zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB, " +
                "PRIMARY KEY (zoom_level, tile_column, tile_row))"
        )
        db.beginTransaction()
        try {
            val meta = listOf(
                "name" to name,
                "format" to "png",
                "bounds" to bounds,
                "minzoom" to minZoom.toString(),
                "maxzoom" to maxZoom.toString(),
                "type" to "baselayer",
                "version" to "1.0",
                "description" to "Carte hors ligne CarteSignal",
                "attribution" to "© OpenStreetMap contributors"
            )
            for ((k, v) in meta) {
                db.execSQL("INSERT INTO metadata (name, value) VALUES (?, ?)", arrayOf(k, v))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        db.close()
    }
}

/** Calcul des tuiles slippy-map (XYZ) couvrant un cercle. */
object TileMath {

    fun lonToX(lon: Double, z: Int): Int {
        val n = 1 shl z
        return floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun latToY(lat: Double, z: Int): Int {
        val n = 1 shl z
        val r = Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878))
        return floor((1.0 - ln(tan(r) + 1.0 / cos(r)) / Math.PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }

    data class Range(val x0: Int, val x1: Int, val y0: Int, val y1: Int) {
        val count: Int get() = (x1 - x0 + 1).toLong().let { dx ->
            val dy = (y1 - y0 + 1)
            (dx * dy).toInt()
        }
    }

    /** Rectangle de tuiles couvrant le cercle (center, radiusKm) au zoom z. */
    fun range(centerLat: Double, centerLon: Double, radiusKm: Double, z: Int): Range {
        val dLat = radiusKm / 111.32
        val dLon = radiusKm / (111.32 * cos(Math.toRadians(centerLat)).coerceAtLeast(0.01))
        val x0 = lonToX(centerLon - dLon, z)
        val x1 = lonToX(centerLon + dLon, z)
        val y0 = latToY(centerLat + dLat, z) // nord = y petit
        val y1 = latToY(centerLat - dLat, z)
        return Range(x0, x1, y0, y1)
    }

    fun estimateTiles(centerLat: Double, centerLon: Double, radiusKm: Double, minZoom: Int, maxZoom: Int): Int {
        var total = 0L
        for (z in minZoom..maxZoom) {
            val r = range(centerLat, centerLon, radiusKm, z)
            total += r.count.toLong()
        }
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun boundsString(centerLat: Double, centerLon: Double, radiusKm: Double): String {
        val dLat = radiusKm / 111.32
        val dLon = radiusKm / (111.32 * cos(Math.toRadians(centerLat)).coerceAtLeast(0.01))
        return listOf(centerLon - dLon, centerLat - dLat, centerLon + dLon, centerLat + dLat)
            .joinToString(",") { "%.6f".format(it) }
    }
}
