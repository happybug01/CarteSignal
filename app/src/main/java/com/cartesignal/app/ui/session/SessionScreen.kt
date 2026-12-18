package com.cartesignal.app.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DirectionsTransit
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.data.db.SessionMode
import com.cartesignal.app.data.db.TransportEventEntity
import com.cartesignal.app.service.SessionService
import com.cartesignal.app.signal.SignalReader
import com.cartesignal.app.transport.TransportData
import com.cartesignal.app.stats.Stats
import com.cartesignal.app.ui.components.PermissionGateCard
import com.cartesignal.app.ui.components.SectionTitle
import com.cartesignal.app.ui.components.SignalBars
import com.cartesignal.app.ui.components.StatCard
import com.cartesignal.app.ui.components.TechChip
import com.cartesignal.app.ui.components.hasRequiredPermissions
import com.cartesignal.app.ui.theme.techColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

class SessionViewModel(app: SignalMapApp) : ViewModel() {
    private val repo = app.repo

    val activeSession = repo.activeSession.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val activeSamples: Flow<List<SampleEntity>> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(emptyList()) else repo.samplesBySessionFlow(s.id)
    }
    val lastSample = repo.lastSample.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val wifiCount: Flow<Int> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(0) else repo.wifiCountFlow(s.id)
    }
    val btCount: Flow<Int> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(0) else repo.btCountFlow(s.id)
    }
    val mockGpsEnabled: Boolean = app.repo.mockGpsEnabled
    val transportEvents: Flow<List<TransportEventEntity>> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(emptyList()) else repo.transportEventsBySessionFlow(s.id)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(app: SignalMapApp) {
    val vm: SessionViewModel = viewModel { SessionViewModel(app) }
    val context = LocalContext.current
    val active by vm.activeSession.collectAsStateWithLifecycle(null)
    val samples by vm.activeSamples.collectAsStateWithLifecycle(emptyList())
    val last by vm.lastSample.collectAsStateWithLifecycle(null)
    val wifiCount by vm.wifiCount.collectAsStateWithLifecycle(0)
    val btCount by vm.btCount.collectAsStateWithLifecycle(0)
    // copies locales pour les smart casts
    val act: com.cartesignal.app.data.db.SessionEntity? = active
    val lastS: SampleEntity? = last

    var name by remember { mutableStateOf(SessionService.defaultName()) }
    var permsGranted by remember { mutableStateOf(hasRequiredPermissions(context)) }
    var mode by remember { mutableStateOf(SessionMode.GPS) }
    val isTransport = mode == SessionMode.TRANSPORT || mode == SessionMode.TRANSPORT_AUTO
    var showLinePicker by remember { mutableStateOf(false) }
    var selectedLine by remember { mutableStateOf<TransportData.Line?>(null) }
    val lines = remember { TransportData.load(context) }
    // Opérateur suivi : détection auto (SIM données) + choix manuel parmi les SIM/eSIM actives
    val operators = remember { SignalReader(context).availableOperators() }
    var operatorFilter by remember { mutableStateOf<String?>(null) }
    var showOperatorPicker by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (operatorFilter == null) operatorFilter = SignalReader(context).currentDataOperator()
    }
    val events by vm.transportEvents.collectAsStateWithLifecycle(emptyList())
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active?.id) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    val distance = remember(samples, app.repo.antiJumpEnabled) { Stats.distanceOf(samples, app.repo.antiJumpEnabled) }
    val elapsed = act?.let { now - it.startedAt } ?: 0L

    Scaffold(
        topBar = { TopAppBar(title = { Text("Session", fontWeight = FontWeight.Bold) }) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PermissionGateCard(onChanged = { permsGranted = it })

            if (act == null) {
                // ---- Écran de démarrage ----
                Card(shape = RoundedCornerShape(24.dp)) {
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            androidx.compose.foundation.Image(
                                painter = androidx.compose.ui.res.painterResource(com.cartesignal.app.R.drawable.ic_logo),
                                contentDescription = "Logo CarteSignal",
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                "Nouvelle session",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Avant de partir, lance une session : l'app enregistre en continu ta position GPS et ton signal cellulaire, scanne les Wi-Fi et Bluetooth croisés, puis calcule les kilomètres parcourus à la fin.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Nom de la session") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Text("Mode de position", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = mode == SessionMode.GPS, onClick = { mode = SessionMode.GPS })
                                Text("GPS classique")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = mode == SessionMode.TRANSPORT || mode == SessionMode.TRANSPORT_AUTO,
                                    onClick = { mode = SessionMode.TRANSPORT }
                                )
                                Text("Transport (métro / RER)")
                            }
                        }
                        if (isTransport) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = mode == SessionMode.TRANSPORT, onClick = { mode = SessionMode.TRANSPORT })
                                    Text("Manuel : j'indique les stations")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = mode == SessionMode.TRANSPORT_AUTO, onClick = { mode = SessionMode.TRANSPORT_AUTO })
                                    Text("Auto : détection GPS en station")
                                }
                            }
                        }
                        if (isTransport) {
                            Text(
                                "Le GPS ne passe pas dans les tunnels : choisis ta ligne, puis indique « arrivée » et « départ » à chaque station. Entre deux stations, ta position est interpolée sur la carte (un fix GPS récent sert d'ancre s'il y en a un).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = { showLinePicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.DirectionsTransit, null)
                                Text(
                                    selectedLine?.let { "Ligne : ${it.name}" } ?: "  Choisir une ligne…",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        // Choix de l'opérateur (multi-SIM / eSIM) : détecté auto, modifiable
                        OutlinedButton(onClick = { showOperatorPicker = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.SignalCellularAlt, null)
                            Text(
                                "  Opérateur : ${operatorFilter ?: "Tous les réseaux"}",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Button(
                            onClick = {
                                if (permsGranted) {
                                    if (isTransport && selectedLine == null) {
                                        showLinePicker = true
                                    } else {
                                        SessionService.start(
                                            context,
                                            name.ifBlank { SessionService.defaultName() },
                                            mode,
                                            selectedLine?.id,
                                            selectedLine?.name,
                                            operatorFilter
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(vertical = 8.dp),
                            shape = RoundedCornerShape(999.dp),
                            enabled = permsGranted
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text("  Démarrer la session", style = MaterialTheme.typography.titleMedium)
                        }
                        if (!permsGranted) {
                            Text(
                                "Autorise d'abord la position et les notifications (carte ci-dessus).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            "Pendant la session : position en temps réel, signal (5G/4G+/4G/3G/2G, dBm, barres), scan Wi-Fi toutes les 30 s, scan Bluetooth toutes les 60 s.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // ---- Sélecteur d'opérateur ----
                if (showOperatorPicker) {
                    AlertDialog(
                        onDismissRequest = { showOperatorPicker = false },
                        title = { Text("Opérateur suivi") },
                        text = {
                            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                                itemsIndexed(listOf<String?>(null) + operators) { _, op ->
                                    LineRow2(op ?: "Tous les réseaux", operatorFilter == op) {
                                        operatorFilter = op; showOperatorPicker = false
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showOperatorPicker = false }) { Text("Fermer") }
                        }
                    )
                }

                // ---- Sélecteur de ligne de transport ----
                if (showLinePicker) {
                    AlertDialog(
                        onDismissRequest = { showLinePicker = false },
                        title = { Text("Ligne de transport") },
                        text = {
                            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                                val metros = lines.filter { it.type == "METRO" }
                                val others = lines.filter { it.type != "METRO" }
                                item { Text("Métro", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 6.dp)) }
                                itemsIndexed(metros) { _, line ->
                                    LineRow(line, selectedLine?.id == line.id) {
                                        selectedLine = line; showLinePicker = false
                                    }
                                }
                                item { Text("RER / Transilien", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 6.dp)) }
                                itemsIndexed(others) { _, line ->
                                    LineRow(line, selectedLine?.id == line.id) {
                                        selectedLine = line; showLinePicker = false
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showLinePicker = false }) { Text("Fermer") }
                        }
                    )
                }
            } else {
                // ---- Session en cours ----
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                act.name,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            if (vm.mockGpsEnabled) TechChip("GPS OS")
                        }
                        Text(
                            Stats.formatElapsed(elapsed),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "enregistrement en cours…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(
                        "Distance",
                        Stats.formatDistance(distance),
                        null,
                        Modifier.weight(1f)
                    )
                    StatCard(
                        "Points",
                        "${samples.size}",
                        null,
                        Modifier.weight(1f)
                    )
                }

                // ---- Panneau transport (métro/RER) ----
                if (act.mode == SessionMode.TRANSPORT || act.mode == SessionMode.TRANSPORT_AUTO) {
                    val line = remember(act.transportLineId) { TransportData.lineById(context, act.transportLineId) }
                    Card(shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.DirectionsTransit, null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    line?.let { "Ligne ${it.name}" } ?: "Transport",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (line != null) {
                                    FilterChip(
                                        selected = false,
                                        onClick = {},
                                        label = { Text(line.name) }
                                    )
                                }
                                Text("${events.size} arrêts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (act.mode == SessionMode.TRANSPORT_AUTO) {
                                Text(
                                    "Mode auto : quand le GPS se rafraîchit près d'une station (gare aérienne), l'arrivée/départ est détecté automatiquement et la position est interpolée entre les stations comme en mode manuel.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    "À chaque station : touche « ↓ arrivée » quand le véhicule entre en gare, « ↑ départ » quand il repart. Entre les deux, la position est interpolée sur la carte.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (line != null && act.mode == SessionMode.TRANSPORT) {
                                val scope = rememberCoroutineScope()
                                val lastIdx = events.lastOrNull()?.stationIndex ?: -1
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 320.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    itemsIndexed(line.stations) { idx, st ->
                                        val marked = idx == lastIdx
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    if (marked) MaterialTheme.colorScheme.primaryContainer
                                                    else androidx.compose.ui.graphics.Color.Transparent,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .padding(vertical = 2.dp, horizontal = 6.dp)
                                        ) {
                                            Text(
                                                st.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                                fontWeight = if (marked) FontWeight.Bold else FontWeight.Normal
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        SessionService.reportStationEvent(
                                                            context, act.id,
                                                            TransportEventEntity(
                                                                sessionId = act.id,
                                                                timestamp = System.currentTimeMillis(),
                                                                stationIndex = idx,
                                                                stationName = st.name,
                                                                lat = st.lat, lon = st.lon,
                                                                kind = "ARRIVE"
                                                            )
                                                        )
                                                    }
                                                },
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Default.ArrowDownward, null, modifier = Modifier.size(16.dp))
                                                Text("arrivée", style = MaterialTheme.typography.labelSmall)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        SessionService.reportStationEvent(
                                                            context, act.id,
                                                            TransportEventEntity(
                                                                sessionId = act.id,
                                                                timestamp = System.currentTimeMillis(),
                                                                stationIndex = idx,
                                                                stationName = st.name,
                                                                lat = st.lat, lon = st.lon,
                                                                kind = "DEPART"
                                                            )
                                                        )
                                                    }
                                                },
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Default.ArrowUpward, null, modifier = Modifier.size(16.dp))
                                                Text("départ", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Card(shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle("Signal actuel")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (lastS != null) {
                                TechChip(lastS.tech)
                                SignalBars(lastS.bars, techColor(lastS.tech))
                            }
                            Text(
                                lastS?.dbm?.let { "$it dBm" } ?: "—",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        DetailLine(Icons.Default.Timer, "Échantillon toutes les ${app.repo.sessionSampleSeconds} s")
                        DetailLine(Icons.Default.Straighten, "Précision GPS du dernier point : ${lastS?.accuracy?.let { "±${it.toInt()} m" } ?: "—"}")
                        DetailLine(Icons.Default.SignalCellularAlt, "Vitesse actuelle : ${Stats.formatSpeed(lastS?.speedKmh?.toDouble())}")
                        DetailLine(Icons.Default.Wifi, "$wifiCount scans Wi-Fi enregistrés")
                        DetailLine(Icons.Default.Bluetooth, "$btCount scans Bluetooth enregistrés")
                        lastS?.operator?.let { DetailLine(Icons.Default.SignalCellularAlt, "Opérateur : $it") }
                    }
                }

                Button(
                    onClick = { SessionService.stop(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Default.Stop, null)
                    Text("  Terminer la session", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "À la fin, la session est enregistrée avec son trajet, les kilomètres, le signal moyen et les appareils Wi-Fi/Bluetooth croisés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LineRow2(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LineRow(line: TransportData.Line, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .size(14.dp)
                .background(
                    androidx.compose.ui.graphics.Color(line.color),
                    RoundedCornerShape(999.dp)
                )
        )
        Text(line.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DetailLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
