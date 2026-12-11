package com.cartesignal.app.maps

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.OfflineMapDao
import com.cartesignal.app.data.db.OfflineMapEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class DownloadJob(
    val id: Long,
    val name: String,
    val total: Int,
    val done: Int,
    val running: Boolean,
    val error: String? = null,
    val failed: Int = 0
)

/**
 * Télécharge des tuiles OpenStreetMap dans un fichier MBTiles local.
 * La carte devient ensuite utilisable 100% hors connexion.
 * 2 threads max + User-Agent conforme à la politique d'OSM.
 */
class OfflineMapDownloader(
    private val context: Context,
    private val dao: OfflineMapDao
) {
    private val jobsInternal = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobsFlow: StateFlow<List<DownloadJob>> = jobsInternal.asStateFlow()

    private val executor = Executors.newFixedThreadPool(2)
    private val cancelled = ConcurrentHashMap<Long, Boolean>()

    private fun updateJob(job: DownloadJob) {
        jobsInternal.value = (jobsInternal.value.filter { it.id != job.id } + job).sortedByDescending { it.id }
    }

    /** Lance le téléchargement. Retourne l'id de la carte créée. */
    suspend fun download(
        name: String,
        centerLat: Double,
        centerLon: Double,
        radiusKm: Double,
        minZoom: Int,
        maxZoom: Int
    ): Long {
        val app = context.applicationContext as SignalMapApp
        val safeName = name.ifBlank { "Zone" }.replace(Regex("[^A-Za-z0-9-_ ]"), "_")
        val dir = File(app.filesDir, "maps").apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}_$safeName.mbtiles")
        val total = TileMath.estimateTiles(centerLat, centerLon, radiusKm, minZoom, maxZoom)
        val id = dao.insert(
            OfflineMapEntity(
                name = name.ifBlank { "Zone" },
                filePath = file.absolutePath,
                centerLat = centerLat,
                centerLon = centerLon,
                radiusKm = radiusKm,
                minZoom = minZoom,
                maxZoom = maxZoom,
                tileCount = 0,
                sizeBytes = 0,
                createdAt = System.currentTimeMillis()
            )
        )
        updateJob(DownloadJob(id, name.ifBlank { "Zone" }, total, 0, running = true))
        executor.submit {
            try {
                MbTiles.create(file, safeName, TileMath.boundsString(centerLat, centerLon, radiusKm), minZoom, maxZoom)
                val db = SQLiteDatabase.openOrCreateDatabase(file, null)
                var done = 0
                var failed = 0
                var batch = 0
                db.beginTransaction()
                outer@ for (z in minZoom..maxZoom) {
                    if (cancelled[id] == true) break@outer
                    val r = TileMath.range(centerLat, centerLon, radiusKm, z)
                    for (x in r.x0..r.x1) {
                        for (y in r.y0..r.y1) {
                            if (cancelled[id] == true) break@outer
                            val data = fetchTile(z, x, y)
                            if (data == null) { failed++; continue }
                            val yTms = (1 shl z) - 1 - y // MBTiles est en TMS (y inversé)
                            db.execSQL(
                                "INSERT OR REPLACE INTO tiles (zoom_level, tile_column, tile_row, tile_data) VALUES (?,?,?,?)",
                                arrayOf(z, x, yTms, data)
                            )
                            done++
                            batch++
                            if (batch >= 20) {
                                db.setTransactionSuccessful()
                                db.endTransaction()
                                db.beginTransaction()
                                batch = 0
                                updateJob(DownloadJob(id, name, total, done, running = true, failed = failed))
                                // taille visible en direct sur la carte
                                kotlinx.coroutines.runBlocking {
                                    dao.getById(id)?.let { dao.update(it.copy(tileCount = done, sizeBytes = file.length())) }
                                }
                            }
                        }
                    }
                }
                db.setTransactionSuccessful()
                db.endTransaction()
                db.close()

                if (done == 0 && failed > 0) {
                    throw IllegalStateException("Aucune tuile reçue ($failed échecs, dernière erreur: $lastFetchError)")
                }

                val wasCancelled = cancelled[id] == true
                if (wasCancelled) {
                    file.delete()
                    kotlinx.coroutines.runBlocking { dao.deleteById(id) }
                    updateJob(DownloadJob(id, name, total, done, running = false, error = "Annulé"))
                } else {
                    kotlinx.coroutines.runBlocking {
                        dao.getById(id)?.let { entity ->
                            dao.update(entity.copy(tileCount = done, sizeBytes = file.length()))
                        }
                    }
                    updateJob(DownloadJob(id, name, total, done, running = false, failed = failed))
                }
            } catch (e: Exception) {
                // en cas d'erreur, on ne laisse pas de carte partielle : fichier + entité supprimés
                runCatching { file.delete() }
                runCatching { kotlinx.coroutines.runBlocking { dao.deleteById(id) } }
                updateJob(DownloadJob(id, name, total, 0, running = false, error = e.message ?: "Erreur"))
            } finally {
                cancelled.remove(id)
            }
        }
        return id
    }

    fun cancel(id: Long) {
        cancelled[id] = true
    }

    suspend fun delete(entity: OfflineMapEntity) {
        dao.delete(entity)
        runCatching { File(entity.filePath).delete() }
    }

    @Volatile
    private var lastFetchError: String = "inconnue"

    private fun fetchTile(z: Int, x: Int, y: Int): ByteArray? {
        // Miroirs OSM (politique d'utilisation : UA explicite requis) + secours.
        val hosts = listOf(
            "https://tile.openstreetmap.org",
            "https://a.tile.openstreetmap.org",
            "https://b.tile.openstreetmap.org",
            "https://c.tile.openstreetmap.org"
        )
        for (host in hosts) {
            try {
                val conn = URL("$host/$z/$x/$y.png").openConnection() as HttpURLConnection
                conn.connectTimeout = 12_000
                conn.readTimeout = 12_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "CarteSignal/1.4 (Android; offline map downloader; contact: local app)")
                conn.setRequestProperty("Accept", "image/png,image/*")
                val code = conn.responseCode
                if (code == 200) {
                    return conn.inputStream.use { it.readBytes() }
                }
                lastFetchError = "HTTP $code ($host)"
                conn.disconnect()
            } catch (e: Exception) {
                lastFetchError = e.message ?: e.javaClass.simpleName
            }
        }
        return null
    }
}
