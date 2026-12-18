package com.cartesignal.app.ui.sessions

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsTransit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.SessionMode
import com.cartesignal.app.export.GeoJsonExport
import com.cartesignal.app.stats.Stats
import com.cartesignal.app.transport.TransportData
import com.cartesignal.app.ui.components.SectionTitle
import com.cartesignal.app.ui.components.SignalMapView
import com.cartesignal.app.ui.components.StatCard
import com.cartesignal.app.ui.components.TechChip
import com.cartesignal.app.ui.theme.techColor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SessionDetailViewModel(app: SignalMapApp, val id: Long) : ViewModel() {
    private val repo = app.repo
    val session = repo.sessionFlow(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val samples = repo.samplesBySessionFlow(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val wifis = repo.wifiBySessionFlow(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val bts = repo.btBySessionFlow(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val transportEvents = repo.transportEventsBySessionFlow(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(app: SignalMapApp, id: Long, onBack: () -> Unit) {
    val vm: SessionDetailViewModel = viewModel(key = "detail_$id") { SessionDetailViewModel(app, id) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val session by vm.session.collectAsStateWithLifecycle(null)
    val samples by vm.samples.collectAsStateWithLifecycle(emptyList())
    val wifis by vm.wifis.collectAsStateWithLifecycle(emptyList())
    val bts by vm.bts.collectAsStateWithLifecycle(emptyList())
    val tevents by vm.transportEvents.collectAsStateWithLifecycle(emptyList())

    var showWifi by remember { mutableStateOf(false) }
    var selectedSample by remember { mutableStateOf<com.cartesignal.app.data.db.SampleEntity?>(null) }
    var showBt by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (session == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("Session") }) }) { p ->
            Box(Modifier.fillMaxSize().padding(p))
        }
        return
    }
    val s = session!!
    // Filtre opérateur du détail de session : défaut = opérateur choisi au démarrage
    var operatorFilter by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(s.operatorFilter) { if (operatorFilter == null) operatorFilter = s.operatorFilter }
    val sessionOperators = remember(samples) { samples.mapNotNull { it.operator }.distinct().sorted() }
    val tline = remember(s.mode, s.transportLineId) {
        if (s.mode == SessionMode.TRANSPORT || s.mode == SessionMode.TRANSPORT_AUTO) TransportData.lineById(context, s.transportLineId) else null
    }
    val stats = remember(samples, app.repo.antiJumpEnabled) { Stats.compute(samples, app.repo.antiJumpEnabled) }
    val date = SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.FRANCE).format(Date(s.startedAt))
    val duration = if (s.endedAt != null) Stats.formatDuration(s.endedAt!! - s.startedAt) else "en cours"

    Scaffold(
        topBar = { TopAppBar(title = { Text(s.name, fontWeight = FontWeight.Bold) }) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Filtre par opérateur (multi-SIM / eSIM)
            if (sessionOperators.isNotEmpty()) {
                androidx.compose.foundation.layout.Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    (listOf<String?>(null) + sessionOperators).forEach { op ->
                        FilterChip(
                            selected = operatorFilter == op,
                            onClick = { operatorFilter = op },
                            label = { Text(op ?: "Tous", style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // Carte du trajet
            Card(shape = RoundedCornerShape(24.dp)) {
                Box(Modifier.height(280.dp)) {
                    SignalMapView(
                        sessionSamples = samples,
                        sessions = listOf(s),
                        showSessionsOnly = true,
                        focusSessionId = s.id,
                        autoFit = true,
                        transportLine = tline,
                        transportEvents = tevents,
                        operatorFilter = operatorFilter,
                        onSelectSample = { id ->
                            scope.launch {
                                if (id != null) selectedSample = app.repo.sampleById(id)
                            }
                        }
                    )
                }
            }

            // Mode de la session
            if (s.mode == SessionMode.TRANSPORT || s.mode == SessionMode.TRANSPORT_AUTO) {
                Card(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DirectionsTransit, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "  Session transport${s.transportLineName?.let { " — ligne $it" } ?: ""}${if (s.mode == SessionMode.TRANSPORT_AUTO) " (auto)" else " (manuel)"}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            "Position interpolée entre les stations (le GPS ne passe pas dans les tunnels). ${tevents.size} événements enregistrés.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        tevents.forEach { e ->
                            val heure = SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date(e.timestamp))
                            Text(
                                "${if (e.kind == "ARRIVE") "↓ arrivée" else "↑ départ"}  •  ${e.stationName}  •  $heure",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            Text(date, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Distance", Stats.formatDistance(stats.distanceMeters), "totale", Modifier.weight(1f))
                StatCard("Mesurée", Stats.formatDistance(stats.measuredDistanceMeters), "réseau + GPS", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Durée", duration, null, Modifier.weight(1f))
                StatCard("Points", "${stats.pointCount}", null, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Signal moy.", stats.avgDbm?.let { "$it dBm" } ?: "—", "${stats.dominantTech} dominant", Modifier.weight(1f))
                StatCard("Vitesse moy.", Stats.formatSpeed(stats.avgSpeedKmh), null, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Vitesse max", Stats.formatSpeed(stats.maxSpeedKmh), null, Modifier.weight(1f))
                Spacer(Modifier.weight(1f))
            }

            // Répartition des technologies
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Couverture rencontrée")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Technologie dominante : ", style = MaterialTheme.typography.bodyMedium)
                        TechChip(stats.dominantTech)
                    }
                    val total = stats.pointCount.coerceAtLeast(1)
                    stats.breakdown.forEach { (tech, count) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tech, Modifier.weight(0.2f), style = MaterialTheme.typography.labelMedium, color = techColor(tech))
                            LinearProgressIndicator(
                                progress = { count.toFloat() / total },
                                modifier = Modifier.weight(1f),
                                color = techColor(tech)
                            )
                            Text("${count * 100 / total} %", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Wi-Fi croisés
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Wifi, null, tint = MaterialTheme.colorScheme.primary)
                        Text("  ${s.uniqueWifi} réseaux Wi-Fi croisés", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showWifi = !showWifi }) {
                            Text(if (showWifi) "Masquer" else "Voir")
                        }
                    }
                    if (showWifi) {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(wifis.distinctBy { it.bssid }.take(200)) { w ->
                                Text(
                                    "${w.ssid}  •  ${w.bssid}  •  ${w.levelDbm} dBm  •  ${w.frequencyMhz} MHz",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // Fiche d'un point touché sur la carte
            if (selectedSample != null) {
                ModalBottomSheet(onDismissRequest = { selectedSample = null }) {
                    com.cartesignal.app.ui.home.SampleDetailSheet(selectedSample!!, onDelete = { sample ->
                        scope.launch {
                            app.repo.deleteSample(sample.id)
                            selectedSample = null
                        }
                    })
                }
            }

            // Bluetooth croisés
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bluetooth, null, tint = MaterialTheme.colorScheme.primary)
                        Text("  ${s.uniqueBt} appareils Bluetooth croisés", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showBt = !showBt }) {
                            Text(if (showBt) "Masquer" else "Voir")
                        }
                    }
                    if (showBt) {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(bts.distinctBy { it.address }.take(200)) { b ->
                                Text(
                                    "${b.name ?: "Appareil inconnu"}  •  ${b.address}  •  ${b.rssi} dBm  •  ${b.deviceType}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        val uri = GeoJsonExport.writeToCache(
                            context,
                            "session_${s.id}.geojson",
                            GeoJsonExport.sessionGeoJson(s, samples)
                        )
                        context.startActivity(
                            Intent.createChooser(
                                GeoJsonExport.shareIntent(context, uri),
                                "Exporter la session"
                            )
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, null)
                    Text("  GeoJSON")
                }
                Button(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.weight(1f),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Default.Delete, null)
                    Text("  Supprimer")
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer cette session ?") },
            text = { Text("Le trajet, les points et les scans seront supprimés définitivement.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        app.repo.deleteSession(id)
                        onBack()
                    }
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } }
        )
    }
}
