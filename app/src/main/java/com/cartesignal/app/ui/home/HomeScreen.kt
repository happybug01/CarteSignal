package com.cartesignal.app.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cartesignal.app.R
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.OfflineMapEntity
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.SessionEntity
import com.cartesignal.app.data.db.SessionMode
import com.cartesignal.app.data.db.Source
import com.cartesignal.app.loc.LocationTracker
import com.cartesignal.app.signal.Tech
import com.cartesignal.app.transport.TransportData
import com.cartesignal.app.ui.components.PermissionGateCard
import com.cartesignal.app.ui.components.SignalBars
import com.cartesignal.app.ui.components.SignalMapView
import com.cartesignal.app.ui.components.TechChip
import com.cartesignal.app.ui.theme.techColor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow as KMutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeViewModel(app: SignalMapApp) : ViewModel() {
    private val repo = app.repo

    val sessions = repo.sessions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sessionSamples = repo.sessionSamples.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val backgroundSamples = repo.backgroundSamples.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activeSession = repo.activeSession.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val lastSample = repo.lastSample.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val activeOfflineMap = repo.activeOfflineMap.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val showSessionsOnly = MutableStateFlow(true)
    private val selectedId = MutableStateFlow<Long?>(null)
    val selectedSample: Flow<SampleEntity?> =
        selectedId.flatMapLatest { id -> if (id == null) flowOf(null) else repo.sampleFlow(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun select(id: Long?) { selectedId.value = id }

    val transportEvents = KMutableStateFlow<List<com.cartesignal.app.data.db.TransportEventEntity>>(emptyList())

    fun watchTransportEvents(sessionId: Long) {
        _transportJob?.cancel()
        _transportJob = viewModelScope.launch {
            repo.transportEventsBySessionFlow(sessionId).collect { transportEvents.value = it }
        }
    }

    private var _transportJob: kotlinx.coroutines.Job? = null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: SignalMapApp, onOpenSession: () -> Unit) {
    val vm: HomeViewModel = viewModel { HomeViewModel(app) }
    val context = LocalContext.current
    val showSessionsOnly by vm.showSessionsOnly.collectAsStateWithLifecycle(true)
    val sessions by vm.sessions.collectAsStateWithLifecycle(emptyList())
    val sessionSamples by vm.sessionSamples.collectAsStateWithLifecycle(emptyList())
    val bgSamples by vm.backgroundSamples.collectAsStateWithLifecycle(emptyList())
    val active by vm.activeSession.collectAsStateWithLifecycle(null)
    val selected by vm.selectedSample.collectAsStateWithLifecycle(null)
    val offlineMap by vm.activeOfflineMap.collectAsStateWithLifecycle(null)
    val transportEvents by vm.transportEvents.collectAsState()
    // copies locales pour permettre les smart casts (les State déléguées ne le permettent pas)
    val om: OfflineMapEntity? = offlineMap
    val act: SessionEntity? = active
    val sel: SampleEntity? = selected

    // ---- Ma position (point bleu « tu es ici ») ----
    var myLoc by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var centerRequest by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(1000); now = System.currentTimeMillis() }
    }
    DisposableEffect(Unit) {
        val tracker = LocationTracker(context)
        val hasPerm = com.cartesignal.app.ui.components.hasRequiredPermissions(context)
        if (hasPerm) {
            @Suppress("MissingPermission")
            tracker.start(1000L, 0f) { loc -> myLoc = loc.latitude to loc.longitude }
            tracker.lastKnown()?.let { myLoc = it.latitude to it.longitude }
        }
        onDispose { tracker.stop() }
    }
    val initialCenter = remember(myLoc) { myLoc?.let { org.osmdroid.util.GeoPoint(it.first, it.second) } }

    // ---- Filtre opérateur (vue Sessions : voir la qualité d'un seul réseau) ----
    var operatorFilter by remember { mutableStateOf<String?>(null) }
    val sessionOperators = remember(sessionSamples) {
        sessionSamples.mapNotNull { it.operator }.distinct().sorted()
    }

    // ---- Session transport en cours : ligne + événements + position interpolée ----
    LaunchedEffect(act?.id, act?.mode) {
        if (act != null && (act.mode == SessionMode.TRANSPORT || act.mode == SessionMode.TRANSPORT_AUTO)) vm.watchTransportEvents(act.id)
    }
    val transportLine = remember(act?.transportLineId) {
        if (act?.mode == SessionMode.TRANSPORT || act?.mode == SessionMode.TRANSPORT_AUTO) TransportData.lineById(context, act.transportLineId) else null
    }
    val livePosition = remember(transportLine, transportEvents, now, act?.mode) {
        val line = transportLine
        if (line != null && (act?.mode == SessionMode.TRANSPORT || act?.mode == SessionMode.TRANSPORT_AUTO) && transportEvents.isNotEmpty()) {
            TransportData.positionAt(line, transportEvents, now)
        } else null
    }

    // technologies présentes pour la légende
    val legend = remember(sessionSamples, bgSamples, showSessionsOnly) {
        val all = if (showSessionsOnly) sessionSamples else sessionSamples + bgSamples
        Tech.order.filter { t -> all.any { it.tech == t } }
            .map { t -> t to all.count { it.tech == t } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_logo),
                            contentDescription = "Logo CarteSignal",
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Text("CarteSignal", fontWeight = FontWeight.Bold)
                            Text(
                                if (om != null) "Hors ligne : ${om.name}" else "Tuiles OpenStreetMap",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Carte plein écran
            SignalMapView(
                modifier = Modifier.fillMaxSize(),
                offlineMap = om,
                sessions = sessions,
                sessionSamples = sessionSamples,
                backgroundSamples = bgSamples,
                showSessionsOnly = showSessionsOnly,
                onSelectSample = { id -> vm.select(id) },
                initialCenter = initialCenter,
                myLocation = myLoc,
                transportLine = transportLine,
                transportEvents = transportEvents,
                livePosition = livePosition,
                centerOn = centerRequest,
                operatorFilter = if (showSessionsOnly) operatorFilter else null
            )

            // Contrôles flottants par-dessus la carte
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PermissionGateCard()

                if (act != null) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSession() },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Row(
                            Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text("Session « ${act.name} » en cours", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Enregistrement continu de la couverture…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }

                // Filtre par opérateur (vue « Sessions » uniquement : la vue « Tout » montre tous les réseaux)
                if (showSessionsOnly && sessionOperators.isNotEmpty()) {
                    val chips = listOf<String?>(null) + sessionOperators
                    androidx.compose.foundation.layout.Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        chips.forEach { op ->
                            FilterChip(
                                selected = operatorFilter == op,
                                onClick = { operatorFilter = op },
                                label = { Text(op ?: "Tous", style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }

                // Sélecteur des deux vues de carte (flottant)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(999.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(4.dp)) {
                        SegmentedButton(
                            selected = showSessionsOnly,
                            onClick = { vm.showSessionsOnly.value = true },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text("Sessions") }
                        SegmentedButton(
                            selected = !showSessionsOnly,
                            onClick = { vm.showSessionsOnly.value = false },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("Tout") }
                    }
                }
            }

            // Légende flottante
            if (legend.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        legend.forEach { (tech, count) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(9.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(techColor(tech))
                                )
                                Text("$tech ($count)", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            if (myLoc != null) {
                FloatingActionButton(
                    onClick = { centerRequest = myLoc },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Icon(Icons.Default.MyLocation, "Centrer sur ma position")
                }
            }

            if (sel != null) {
                val scope = rememberCoroutineScope()
                ModalBottomSheet(onDismissRequest = { vm.select(null) }) {
                    SampleDetailSheet(sel, onDelete = { sample ->
                        scope.launch {
                            app.repo.deleteSample(sample.id)
                            vm.select(null)
                        }
                    })
                }
            }
        }
    }
}

@Composable
fun SampleDetailSheet(s: SampleEntity, onDelete: ((SampleEntity) -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TechChip(s.tech)
            SignalBars(s.bars, techColor(s.tech))
            Text(
                SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.FRANCE).format(Date(s.timestamp)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            "Signal : ${s.dbm?.let { "$it dBm" } ?: "inconnu"}" +
                (s.rsrq?.let { "  •  RSRQ $it dB" } ?: "") +
                (s.snr?.let { "  •  SNR $it dB" } ?: ""),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold
        )
        DetailRow("Source", if (s.source == Source.SESSION) "Session #${s.sessionId}" else "Collecte continue")
        DetailRow("Opérateur", s.operator ?: "—")
        DetailRow("MCC-MNC", s.mccMnc ?: "—")
        DetailRow("Cellule", listOfNotNull(s.cellId?.let { "CID $it" }, s.tac?.let { "TAC $it" }).joinToString(" • ").ifEmpty { "—" })
        DetailRow("Position", "%.5f, %.5f".format(s.lat, s.lon) + (s.accuracy?.let { "  (±${it.toInt()} m)" } ?: ""))
        DetailRow("Itinérance", if (s.roaming) "oui" else "non")
        s.speedKmh?.let { DetailRow("Vitesse", "%.0f km/h".format(it)) }
        s.batteryLevel?.let { lvl ->
            val charge = if (s.batteryCharging == true) " (charge)" else ""
            DetailRow("Batterie", "$lvl %$charge")
        }
        if (onDelete != null) {
            androidx.compose.material3.OutlinedButton(
                onClick = { onDelete(s) },
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("Supprimer ce point")
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
