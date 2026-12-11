package com.cartesignal.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cartesignal.app.data.db.OfflineMapEntity
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.SessionEntity
import com.cartesignal.app.data.db.TransportEventEntity
import com.cartesignal.app.signal.Tech
import com.cartesignal.app.transport.TransportData
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.modules.ArchiveFileFactory
import org.osmdroid.tileprovider.modules.MapTileFileArchiveProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.compass.CompassOverlay
import java.io.File

private const val MAX_MARKERS = 2500

/** Registre no-op : osmdroid peut déréférencer le callback sans null-check. */
private val NOOP_REGISTER_RECEIVER = object : org.osmdroid.tileprovider.IRegisterReceiver {
    override fun registerReceiver(
        receiver: android.content.BroadcastReceiver?,
        filter: android.content.IntentFilter?
    ): android.content.Intent? = null

    override fun unregisterReceiver(receiver: android.content.BroadcastReceiver?) = Unit

    override fun destroy() = Unit
}

/**
 * Carte osmdroid réutilisable.
 * - provider de tuiles MBTiles local si une carte hors ligne est active, sinon OSM en ligne
 * - tracés de sessions colorés par technologie (vue « Sessions »)
 * - pastilles par échantillon (vue « Tout »)
 */
@Composable
fun SignalMapView(
    modifier: Modifier = Modifier,
    offlineMap: OfflineMapEntity? = null,
    sessions: List<SessionEntity> = emptyList(),
    sessionSamples: List<SampleEntity> = emptyList(),
    backgroundSamples: List<SampleEntity> = emptyList(),
    showSessionsOnly: Boolean = true,
    focusSessionId: Long? = null,
    onSelectSample: (Long?) -> Unit = {},
    initialCenter: GeoPoint? = null,
    autoFit: Boolean = true,
    /** Position GPS actuelle « tu es ici » (lat, lon) */
    myLocation: Pair<Double, Double>? = null,
    /** Ligne de transport affichée (session en mode TRANSPORT) */
    transportLine: TransportData.Line? = null,
    /** Événements arrivée/départ de la session transport en cours */
    transportEvents: List<TransportEventEntity> = emptyList(),
    /** Position interpolée en direct pendant une session transport */
    livePosition: Pair<Double, Double>? = null,
    /** Demande de centrage (ex. bouton « ma position ») */
    centerOn: Pair<Double, Double>? = null,
    /** Filtre opérateur : si renseigné, seuls les échantillons de cet opérateur sont dessinés */
    operatorFilter: String? = null
) {
    val context = LocalContext.current
    val mapRef = remember { mutableStateOf<MapView?>(null) }
    val dotCache = remember { mutableMapOf<Int, Drawable>() }
    // réinitialisé quand on change de carte hors ligne (sinon le cadrage auto ne se refait pas)
    var fitted by remember(offlineMap?.filePath) { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    key(offlineMap?.filePath ?: "online") {
        AndroidView(
            modifier = modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    setMultiTouchControls(true)
                    setBuiltInZoomControls(false)
                    if (offlineMap != null) {
                        setUseDataConnection(false)
                        try {
                            val archive = ArchiveFileFactory.getArchiveFile(File(offlineMap.filePath))
                            val provider = MapTileProviderArray(
                                TileSourceFactory.MAPNIK,
                                NOOP_REGISTER_RECEIVER,
                                arrayOf(
                                    MapTileFileArchiveProvider(
                                        NOOP_REGISTER_RECEIVER,
                                        TileSourceFactory.MAPNIK,
                                        arrayOf(archive)
                                    )
                                )
                            )
                            setTileProvider(provider)
                        } catch (_: Exception) {
                            setUseDataConnection(true)
                        }
                    } else {
                        setUseDataConnection(true)
                    }
                    setTileSource(TileSourceFactory.MAPNIK)
                    overlays.add(CompassOverlay(ctx, this))
                    controller.setZoom(15.0)
                    controller.setCenter(initialCenter ?: GeoPoint(46.6, 2.6))
                    onResume()
                    mapRef.value = this
                }
            }
        )
    }

    LaunchedEffect(centerOn) {
        centerOn?.let { (la, lo) ->
            mapRef.value?.controller?.animateTo(GeoPoint(la, lo))
            mapRef.value?.controller?.setZoom(16.0)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapRef.value?.onResume()
                Lifecycle.Event.ON_PAUSE -> mapRef.value?.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapRef.value?.onPause()
        }
    }

    LaunchedEffect(
        mapRef.value, sessions, sessionSamples, backgroundSamples,
        showSessionsOnly, focusSessionId, myLocation, transportLine,
        transportEvents, livePosition, operatorFilter
    ) {
        val mv = mapRef.value ?: return@LaunchedEffect
        // filtre opérateur (vue Sessions / détail) : null = tous les opérateurs
        val filtered = if (operatorFilter == null) sessionSamples
            else sessionSamples.filter { it.operator == operatorFilter }
        rebuildOverlays(
            mv, context, dotCache,
            sessions, filtered, backgroundSamples,
            showSessionsOnly, focusSessionId, onSelectSample,
            myLocation, transportLine, transportEvents, livePosition
        )
        if (autoFit && !fitted) {
            val pts = buildList {
                (if (operatorFilter == null) sessionSamples else sessionSamples.filter { it.operator == operatorFilter })
                    .forEach { add(GeoPoint(it.lat, it.lon)) }
                if (!showSessionsOnly) backgroundSamples.forEach { add(GeoPoint(it.lat, it.lon)) }
            }
            if (pts.size >= 2) {
                fitted = true
                try {
                    mv.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts), false, 140)
                } catch (_: Exception) {
                    mv.controller.setCenter(pts[pts.size / 2])
                }
            } else if (pts.size == 1) {
                fitted = true
                mv.controller.setCenter(pts[0])
            } else if (initialCenter != null) {
                fitted = true
                mv.controller.setCenter(initialCenter)
                mv.controller.setZoom(15.0)
            }
        }
        mv.invalidate()
    }
}

private fun rebuildOverlays(
    mv: MapView,
    context: Context,
    dotCache: MutableMap<Int, Drawable>,
    sessions: List<SessionEntity>,
    sessionSamples: List<SampleEntity>,
    backgroundSamples: List<SampleEntity>,
    showSessionsOnly: Boolean,
    focusSessionId: Long?,
    onSelectSample: (Long?) -> Unit,
    myLocation: Pair<Double, Double>?,
    transportLine: TransportData.Line?,
    transportEvents: List<TransportEventEntity>,
    livePosition: Pair<Double, Double>?
) {
    mv.overlays.removeAll { it is Polyline || it is Marker }

    val bySession = sessionSamples.groupBy { it.sessionId }
    val sessionsToDraw = if (focusSessionId != null) sessions.filter { it.id == focusSessionId } else sessions

    // 1) Tracés des sessions, colorés par tronçon de technologie
    for (s in sessionsToDraw) {
        val samples = bySession[s.id].orEmpty()
        if (samples.size < 2) continue
        addTechPolylines(mv, samples)
        addDot(mv, context, dotCache, samples.first(), 0xFF059669.toInt(), onSelectSample)
        addDot(mv, context, dotCache, samples.last(), 0xFF0F172A.toInt(), onSelectSample)
    }

    // 2) Points individuels
    if (showSessionsOnly) {
        // vue « Sessions » propre : tracé uniquement, points seulement si peu nombreux
        if (sessionSamples.size <= 600) {
            for (s in sessionSamples) addDot(mv, context, dotCache, s, Tech.color(s.tech), onSelectSample)
        }
    } else {
        // vue « Tout » : sessions + points de fond
        val sessionPts = if (sessionSamples.size > MAX_MARKERS)
            sessionSamples.takeLast(MAX_MARKERS) else sessionSamples
        val bgPts = if (backgroundSamples.size > MAX_MARKERS)
            backgroundSamples.takeLast(MAX_MARKERS) else backgroundSamples
        for (s in sessionPts) addDot(mv, context, dotCache, s, Tech.color(s.tech), onSelectSample)
        for (s in bgPts) addDot(mv, context, dotCache, s, Tech.color(s.tech), onSelectSample)
    }

    // 3) Tracé de la ligne de transport + stations + événements (session en mode TRANSPORT)
    transportLine?.let { line ->
        for (shape in line.shapes) {
            if (shape.size < 2) continue
            val pl = Polyline(mv)
            pl.setPoints(shape.map { GeoPoint(it.second, it.first) })
            pl.color = line.color and 0x8FFFFFFF.toInt()
            pl.width = 7f
            pl.title = line.name
            mv.overlays.add(pl)
        }
        for ((idx, st) in line.stations.withIndex()) {
            val m = Marker(mv)
            m.position = GeoPoint(st.lat, st.lon)
            m.icon = dot(context, 0xFF6B7280.toInt(), dotCache)
            m.title = "${line.name} • ${st.name}"
            m.relatedObject = "station_$idx"
            mv.overlays.add(m)
        }
        for (e in transportEvents) {
            val m = Marker(mv)
            m.position = GeoPoint(e.lat, e.lon)
            m.icon = dot(context, 0xFF111827.toInt(), dotCache)
            m.title = "${if (e.kind == "ARRIVE") "↓ arrivée" else "↑ départ"} • ${e.stationName}"
            mv.overlays.add(m)
        }
    }

    // 4) Position interpolée en direct (session transport en cours)
    livePosition?.let { (la, lo) ->
        val m = Marker(mv)
        m.position = GeoPoint(la, lo)
        m.icon = dot(context, 0xFF2563EB.toInt(), dotCache)
        m.title = "Position estimée (interpolation)"
        mv.overlays.add(m)
    }

    // 5) « Tu es ici » — position GPS actuelle
    myLocation?.let { (la, lo) ->
        val m = Marker(mv)
        m.position = GeoPoint(la, lo)
        m.icon = myDot(context, dotCache)
        m.title = "Ma position"
        mv.overlays.add(m)
    }
}

/** Pastille bleue « tu es ici » avec halo. */
private fun myDot(context: Context, cache: MutableMap<Int, Drawable>): Drawable {
    cache[0xFF2563EB.toInt() + 1]?.let { return it }
    val size = (34 * context.resources.displayMetrics.density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x552563EB; this.style = Paint.Style.FILL }
    c.drawCircle(size / 2f, size / 2f, size / 2f - 1f, halo)
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt(); this.style = Paint.Style.STROKE; this.strokeWidth = 3f }
    c.drawCircle(size / 2f, size / 2f, size / 2f - 5f, ring)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF2563EB.toInt() }
    c.drawCircle(size / 2f, size / 2f, size / 2f - 7f, fill)
    val d = BitmapDrawable(context.resources, bmp)
    cache[0xFF2563EB.toInt() + 1] = d
    return d
}

/**Découpe le trajet en tronçons consécutifs de même technologie, un Polyline par tronçon. */
private fun addTechPolylines(mv: MapView, samples: List<SampleEntity>) {
    var start = 0
    for (i in 1..samples.size) {
        if (i == samples.size || samples[i].tech != samples[start].tech) {
            if (i - start >= 2) {
                val pts = samples.subList(start, i).map { GeoPoint(it.lat, it.lon) }
                val pl = Polyline(mv)
                pl.setPoints(pts)
                pl.color = Tech.color(samples[start].tech)
                pl.width = 9f
                pl.title = samples[start].tech
                mv.overlays.add(pl)
            }
            start = i
        }
    }
}

private fun addDot(
    mv: MapView,
    context: Context,
    cache: MutableMap<Int, Drawable>,
    s: SampleEntity,
    color: Int,
    onSelectSample: (Long?) -> Unit
) {
    val m = Marker(mv)
    m.position = GeoPoint(s.lat, s.lon)
    m.icon = dot(context, color, cache)
    m.title = "${s.tech} • ${s.dbm?.let { "$it dBm" } ?: "?"}"
    m.relatedObject = s.id
    m.setOnMarkerClickListener { _, _ ->
        onSelectSample(s.id)
        true
    }
    mv.overlays.add(m)
}

private fun dot(context: Context, color: Int, cache: MutableMap<Int, Drawable>): Drawable {
    cache[color]?.let { return it }
    val size = (26 * context.resources.displayMetrics.density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() }
    c.drawCircle(size / 2f, size / 2f, size / 2f - 1f, stroke)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    c.drawCircle(size / 2f, size / 2f, size / 2f - 4.5f, fill)
    val d = BitmapDrawable(context.resources, bmp)
    cache[color] = d
    return d
}
