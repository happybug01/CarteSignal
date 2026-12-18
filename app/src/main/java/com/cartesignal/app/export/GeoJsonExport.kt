package com.cartesignal.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.SessionEntity
import com.cartesignal.app.stats.Stats
import java.io.File

/** Export GeoJSON (100% local) des sessions et échantillons, partageable ensuite. */
object GeoJsonExport {

    private fun esc(s: String?): String =
        s.orEmpty().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")

    private fun sampleProperties(s: SampleEntity): String =
        "\"time\":${s.timestamp},\"source\":\"${s.source}\",\"sessionId\":${s.sessionId ?: "null"}," +
            "\"tech\":\"${esc(s.tech)}\",\"bars\":${s.bars},\"dbm\":${s.dbm ?: "null"}," +
            "\"rsrq\":${s.rsrq ?: "null"},\"snr\":${s.snr ?: "null"}," +
            "\"operator\":\"${esc(s.operator)}\",\"mccMnc\":\"${esc(s.mccMnc)}\"," +
            "\"cellId\":${s.cellId ?: "null"},\"tac\":${s.tac ?: "null"}," +
            "\"roaming\":${s.roaming},\"speedKmh\":${s.speedKmh ?: "null"}," +
            "\"battery\":${s.batteryLevel ?: "null"},\"accuracy\":${s.accuracy ?: "null"}"

    fun samplesGeoJson(samples: List<SampleEntity>): String {
        val features = samples.joinToString(",") { s ->
            "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[${s.lon},${s.lat}]}," +
                "\"properties\":{${sampleProperties(s)}}}"
        }
        return "{\"type\":\"FeatureCollection\",\"generator\":\"CarteSignal\",\"features\":[$features]}"
    }

    fun sessionGeoJson(session: SessionEntity, samples: List<SampleEntity>): String {
        val coords = samples.joinToString(",") { "[${it.lon},${it.lat}]" }
        return "{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[$coords]}," +
            "\"properties\":{\"type\":\"session\",\"id\":${session.id},\"name\":\"${esc(session.name)}\"," +
            "\"startedAt\":${session.startedAt},\"endedAt\":${session.endedAt ?: "null"}," +
            "\"distanceMeters\":${session.distanceMeters},\"pointCount\":${session.pointCount}," +
            "\"avgDbm\":${session.avgDbm ?: "null"},\"techBreakdown\":${session.techBreakdown}," +
            "\"uniqueWifi\":${session.uniqueWifi},\"uniqueBt\":${session.uniqueBt}}}"
    }

    fun allGeoJson(sessions: List<SessionEntity>, samples: List<SampleEntity>): String {
        val sessionSamples = samples.filter { it.source == "SESSION" && it.sessionId != null }
        val bySession = sessionSamples.groupBy { it.sessionId }
        val features = buildList {
            for (s in sessions) {
                add(sessionGeoJson(s, bySession[s.id].orEmpty()))
            }
            add(samplesGeoJson(samples.filter { it.source == "BACKGROUND" }))
        }
        return "{\"type\":\"FeatureCollection\",\"generator\":\"CarteSignal\",\"features\":[${features.joinToString(",")}]}"
    }

    fun writeToCache(context: Context, fileName: String, content: String): Uri {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, fileName)
        f.writeText(content)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
    }

    fun shareIntent(context: Context, uri: Uri): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "application/geo+json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    fun sessionSummaryText(session: SessionEntity, samples: List<SampleEntity>): String {
        val stats = Stats.compute(samples)
        val sb = StringBuilder()
        sb.appendLine("Session : ${session.name}")
        sb.appendLine("Début : ${java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(session.startedAt))}")
        if (session.endedAt != null) {
            sb.appendLine("Fin : ${java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(session.endedAt))}")
            sb.appendLine("Durée : ${Stats.formatDuration(session.endedAt - session.startedAt)}")
        }
        sb.appendLine("Distance : ${Stats.formatDistance(stats.distanceMeters)}")
        sb.appendLine("Distance mesurée (réseau + GPS) : ${Stats.formatDistance(stats.measuredDistanceMeters)}")
        sb.appendLine("Points : ${stats.pointCount}")
        sb.appendLine("Signal moyen : ${stats.avgDbm?.let { "$it dBm" } ?: "n/d"}")
        sb.appendLine("Technologie dominante : ${stats.dominantTech}")
        sb.appendLine("Répartition : " + stats.breakdown.entries.joinToString { "${it.key} ${it.value}" })
        sb.appendLine("Wi-Fi croisés : ${session.uniqueWifi}  |  Bluetooth croisés : ${session.uniqueBt}")
        return sb.toString()
    }
}
